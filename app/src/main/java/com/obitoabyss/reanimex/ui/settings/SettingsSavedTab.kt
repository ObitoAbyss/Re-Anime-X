package com.obitoabyss.reanimex.ui.settings

import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.runtime.produceState
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.SaveAlt
import com.obitoabyss.reanimex.web.DownloadProgressState
import com.obitoabyss.reanimex.web.DownloadSpeedTier
import com.obitoabyss.reanimex.web.DownloadStatus
import com.obitoabyss.reanimex.web.QueuedDownloadItem
import com.obitoabyss.reanimex.web.InstalledAniyomiExtension
import com.obitoabyss.reanimex.web.DiscordRpcConnectionState
import com.obitoabyss.reanimex.web.RemoteAniyomiExtension
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ModalBottomSheet
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.ImageBitmap
import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Forward10
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.material.icons.outlined.Build as OutlinedBuild
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Replay10
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import kotlin.math.hypot
import kotlin.math.roundToInt
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obitoabyss.reanimex.BuildConfig
import com.obitoabyss.reanimex.data.AppSettings
import com.obitoabyss.reanimex.data.DebugLogEntry
import com.obitoabyss.reanimex.data.SitePrefs
import com.obitoabyss.reanimex.ui.theme.CyanAccent
import com.obitoabyss.reanimex.ui.theme.DangerRed
import com.obitoabyss.reanimex.ui.theme.LimeAccent
import com.obitoabyss.reanimex.ui.theme.ObsidianBg
import com.obitoabyss.reanimex.ui.theme.ObsidianBorder
import com.obitoabyss.reanimex.ui.theme.ObsidianCard
import com.obitoabyss.reanimex.ui.theme.ObsidianInputBorder
import com.obitoabyss.reanimex.ui.theme.ObsidianSurface
import com.obitoabyss.reanimex.ui.theme.TextMuted
import com.obitoabyss.reanimex.ui.theme.TextPrimary
import com.obitoabyss.reanimex.web.EpisodeDownloadMeta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import androidx.compose.runtime.collectAsState
import com.obitoabyss.reanimex.ui.AsyncRemoteImage
import com.obitoabyss.reanimex.ui.LocalBlurUiEnabled
import com.obitoabyss.reanimex.ui.ReAnimeIconPillBar
import com.obitoabyss.reanimex.ui.ReButton
import com.obitoabyss.reanimex.ui.ReGlassDialog
import com.obitoabyss.reanimex.ui.ReConfirmDialog
import com.obitoabyss.reanimex.ui.ReDivider
import com.obitoabyss.reanimex.ui.ReDragHandle
import com.obitoabyss.reanimex.ui.ReInput
import com.obitoabyss.reanimex.ui.ReSection
import com.obitoabyss.reanimex.ui.ReSegmentPill
import com.obitoabyss.reanimex.ui.ReSwitch
import com.obitoabyss.reanimex.ui.ReToggleRow
import com.obitoabyss.reanimex.ui.rememberVerticalDragReorderState

@Composable
internal fun SettingsSavedTab(
    state: SettingsUiState,
    actions: SettingsActions,
    surfaceTileBg: Color,
    onOpenDownloadOptions: () -> Unit,
    onOpenHelperInfo: () -> Unit,
    onRequestClearAll: () -> Unit,
    onRequestDeleteDownload: (EpisodeDownloadMeta) -> Unit
) {
    val settings = state.settings
    val hlsCacheBytes = state.hlsCacheBytes
    val episodeDownloads = state.episodeDownloads
    val downloadQueue = state.downloadQueue
    val isQueuePaused = state.isQueuePaused
    val queueDeferReason = state.queueDeferReason
    val installedExtensions = state.installedExtensions
    val remoteExtensions = state.remoteExtensions
    val extensionStatusText = state.extensionStatusText
    val isCheckingExtensions = state.isCheckingExtensions
    val installingExtensionPkg = state.installingExtensionPkg
    val installingExtensionProgress = state.installingExtensionProgress

    val onUpdateDownloadMethod = actions.onUpdateDownloadMethod
    val onSaveExtensionRepoUrl = actions.onSaveExtensionRepoUrl
    val onSelectPreferredExtension = actions.onSelectPreferredExtension
    val onCheckExtensionUpdates = actions.onCheckExtensionUpdates
    val onInstallExtension = actions.onInstallExtension
    val onUninstallExtension = actions.onUninstallExtension
    val onRefreshInstalledExtensions = actions.onRefreshInstalledExtensions
    val onWatchDownload = actions.onWatchDownload
    val onPlayOfflineEpisode = actions.onPlayOfflineEpisode
    val onReorderQueue = actions.onReorderQueue
    val onReorderQueueKeys = actions.onReorderQueueKeys
    val onCancelDownload = actions.onCancelDownload
    val onDeleteDownload = actions.onDeleteDownload
    val onPauseResumeQueue = actions.onPauseResumeQueue
    val onPauseEpisode = actions.onPauseEpisode
    val onResumeEpisode = actions.onResumeEpisode
    val onMoveQueueTop = actions.onMoveQueueTop
    val onRetryEpisode = actions.onRetryEpisode
    val onRetryAllFailed = actions.onRetryAllFailed
    val onClearQueue = actions.onClearQueue
    val onExportDownload = actions.onExportDownload

    var extRepoInput by remember(settings.extensionRepoUrl) { mutableStateOf(settings.extensionRepoUrl.ifBlank { SitePrefs.DEFAULT_EXTENSION_REPO_URL }) }
    var extFilterInput by remember { mutableStateOf("") }
    var showCustomExtRepo by remember { mutableStateOf(false) }
    val expandedAnime = remember { mutableStateMapOf<String, Boolean>() }
    var savedSubTab by remember { mutableStateOf(if (downloadQueue.isNotEmpty()) 1 else 0) }

    var showDownloadOptionsSheet by remember { mutableStateOf(false) }
    LaunchedEffect(showDownloadOptionsSheet) {
        if (showDownloadOptionsSheet) {
            showDownloadOptionsSheet = false
            onOpenDownloadOptions()
        }
    }
    var showHelperInfoDialog by remember { mutableStateOf(false) }
    LaunchedEffect(showHelperInfoDialog) {
        if (showHelperInfoDialog) {
            showHelperInfoDialog = false
            onOpenHelperInfo()
        }
    }
    var showClearAllConfirm by remember { mutableStateOf(false) }
    LaunchedEffect(showClearAllConfirm) {
        if (showClearAllConfirm) {
            showClearAllConfirm = false
            onRequestClearAll()
        }
    }
    var pendingDeleteDownload by remember { mutableStateOf<EpisodeDownloadMeta?>(null) }
    LaunchedEffect(pendingDeleteDownload) {
        pendingDeleteDownload?.let { target ->
            pendingDeleteDownload = null
            onRequestDeleteDownload(target)
        }
    }

    // Compact Download Engine & Helper Card (reclaims vertical space for Library/Queue)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(surfaceTileBg)
            .border(1.dp, ObsidianBorder, RoundedCornerShape(12.dp))
    ) {
        val isExtMode = settings.downloadMethod == SitePrefs.DOWNLOAD_METHOD_EXTENSION
        val reAnimeInstalled = remember(installedExtensions) {
            installedExtensions.firstOrNull {
                it.pkgName.contains("reanime", ignoreCase = true) ||
                    it.name.contains("reanime", ignoreCase = true) ||
                    it.name.contains("re:anime", ignoreCase = true)
            } ?: installedExtensions.firstOrNull()
        }
        val reAnimeRemote = remember(remoteExtensions) {
            remoteExtensions.firstOrNull {
                it.pkg.contains("reanime", ignoreCase = true) ||
                    it.name.contains("reanime", ignoreCase = true) ||
                    it.name.contains("re:anime", ignoreCase = true)
            }
        }
        var pendingUninstallHelperPkg by remember { mutableStateOf<String?>(null) }

        if (pendingUninstallHelperPkg != null) {
            ReGlassDialog(onDismissRequest = { pendingUninstallHelperPkg = null }) {
                Text("Remove Download Helper?", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "Uninstall the sandboxed Re:ANIME helper and switch downloads back to Built-in?",
                    color = TextMuted,
                    fontSize = 12.5.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ReButton(text = "Cancel", primary = false, onClick = { pendingUninstallHelperPkg = null })
                    ReButton(
                        text = "Uninstall",
                        primary = false,
                        destructive = true,
                        onClick = {
                            val pkg = pendingUninstallHelperPkg
                            pendingUninstallHelperPkg = null
                            if (pkg != null) {
                                onUninstallExtension(pkg)
                                onUpdateDownloadMethod(SitePrefs.DOWNLOAD_METHOD_BUILTIN)
                            }
                        }
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(ObsidianCard)
                        .border(1.dp, ObsidianBorder, RoundedCornerShape(9.dp))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (!isExtMode) LimeAccent else Color.Transparent)
                            .clickable { onUpdateDownloadMethod(SitePrefs.DOWNLOAD_METHOD_BUILTIN) }
                            .padding(vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Built-in",
                            color = if (!isExtMode) ObsidianBg else TextPrimary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (isExtMode) LimeAccent else Color.Transparent)
                            .clickable {
                                onUpdateDownloadMethod(SitePrefs.DOWNLOAD_METHOD_EXTENSION)
                                if (remoteExtensions.isEmpty() && !isCheckingExtensions) {
                                    onCheckExtensionUpdates(SitePrefs.DEFAULT_EXTENSION_REPO_URL)
                                }
                            }
                            .padding(vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Helper",
                            color = if (isExtMode) ObsidianBg else TextPrimary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(ObsidianCard)
                        .border(1.dp, ObsidianBorder, RoundedCornerShape(8.dp))
                        .clickable { showHelperInfoDialog = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Outlined.Info,
                        contentDescription = "Download Engine Info",
                        tint = if (isExtMode) LimeAccent else TextMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Text(
                text = if (isExtMode) {
                    "Sandboxed Re:ANIME helper · auto-falls back to Built-in"
                } else {
                    "Direct WebView HLS capture · multi-audio & MKV"
                },
                color = TextMuted,
                fontSize = 10.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        AnimatedVisibility(visible = isExtMode) {
            val helperHasUpdate = reAnimeInstalled != null && reAnimeRemote != null && reAnimeRemote.code > reAnimeInstalled.versionCode
            val isInstallingHelper = installingExtensionPkg != null &&
                (reAnimeRemote?.pkg == installingExtensionPkg || installingExtensionPkg.contains("reanime", ignoreCase = true))
            val localIconBmp by produceState<Bitmap?>(initialValue = null, key1 = reAnimeInstalled?.iconPath) {
                value = withContext(Dispatchers.IO) {
                    reAnimeInstalled?.iconPath?.let { path ->
                        runCatching { BitmapFactory.decodeFile(path) }.getOrNull()
                    }
                }
            }
            Column(modifier = Modifier.fillMaxWidth()) {
                ReDivider()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val iconBmp = localIconBmp
                        if (iconBmp != null) {
                            Image(
                                bitmap = iconBmp.asImageBitmap(),
                                contentDescription = "Re:ANIME Helper Icon",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(1.dp, ObsidianBorder, RoundedCornerShape(8.dp))
                            )
                        } else {
                            AsyncRemoteImage(
                                url = reAnimeRemote?.iconUrl.orEmpty(),
                                fallbackText = "RA",
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.size(34.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = reAnimeInstalled?.name ?: reAnimeRemote?.name ?: "Re:ANIME",
                                    color = TextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (reAnimeInstalled != null) {
                                    Text(
                                        text = "SANDBOX",
                                        color = LimeAccent,
                                        fontSize = 8.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(LimeAccent.copy(alpha = 0.14f))
                                            .padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            val statusLine = when {
                                reAnimeInstalled == null && reAnimeRemote != null -> "Not installed · v${reAnimeRemote.version}"
                                reAnimeInstalled == null -> "Not installed · Tap Install"
                                helperHasUpdate -> "v${reAnimeInstalled.versionName} → v${reAnimeRemote!!.version}"
                                else -> "v${reAnimeInstalled.versionName} · Up to date"
                            }
                            Text(
                                text = statusLine,
                                color = if (helperHasUpdate) LimeAccent else TextMuted,
                                fontSize = 10.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (reAnimeRemote != null) {
                                ReButton(
                                    text = when {
                                        isInstallingHelper -> "${(installingExtensionProgress * 100f).toInt()}%"
                                        reAnimeInstalled == null -> "Install"
                                        helperHasUpdate -> "Update"
                                        else -> "Check"
                                    },
                                    primary = reAnimeInstalled == null || helperHasUpdate,
                                    enabled = !isCheckingExtensions && installingExtensionPkg == null,
                                    onClick = {
                                        if (reAnimeInstalled == null || helperHasUpdate) {
                                            onInstallExtension(reAnimeRemote)
                                        } else {
                                            onCheckExtensionUpdates(SitePrefs.DEFAULT_EXTENSION_REPO_URL)
                                        }
                                    }
                                )
                            } else {
                                ReButton(
                                    text = if (isCheckingExtensions) "..." else if (reAnimeInstalled == null) "Install" else "Check",
                                    primary = reAnimeInstalled == null,
                                    enabled = !isCheckingExtensions && installingExtensionPkg == null,
                                    onClick = { onCheckExtensionUpdates(SitePrefs.DEFAULT_EXTENSION_REPO_URL) }
                                )
                            }
                            if (reAnimeInstalled != null && !isInstallingHelper) {
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(DangerRed.copy(alpha = 0.12f))
                                        .border(1.dp, DangerRed.copy(alpha = 0.28f), RoundedCornerShape(8.dp))
                                        .clickable(enabled = installingExtensionPkg == null) {
                                            pendingUninstallHelperPkg = reAnimeInstalled.pkgName
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Outlined.DeleteOutline,
                                        contentDescription = "Uninstall Helper",
                                        tint = DangerRed,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                    if (isInstallingHelper) {
                        LinearProgressIndicator(
                            progress = { installingExtensionProgress.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = LimeAccent,
                            trackColor = ObsidianBorder
                        )
                    }
                }
            }
        }
    }

    if (!queueDeferReason.isNullOrBlank()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0x22FACC15))
                .border(1.dp, Color(0x66FACC15), RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Outlined.WifiOff, contentDescription = null, tint = Color(0xFFFACC15), modifier = Modifier.size(16.dp))
            Text(queueDeferReason, color = Color(0xFFFDE68A), fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
        }
    }

    val queuedKeySet = remember(downloadQueue) { downloadQueue.map { it.episodeKey }.toHashSet() }
    val completedEpisodes = remember(episodeDownloads, queuedKeySet) {
        episodeDownloads.filter { ep ->
            val inQueue = ep.episodeKey in queuedKeySet
            !inQueue && !ep.isDownloading && (ep.totalBytes > 64 * 1024L || ep.downloadedSegments > 0)
        }
    }
    val savedBytes = remember(completedEpisodes) { completedEpisodes.sumOf { it.totalBytes } }
    val totalStorageBytes = savedBytes + hlsCacheBytes
    val savedRatio = if (totalStorageBytes > 0L) (savedBytes.toFloat() / totalStorageBytes.toFloat()).coerceIn(0f, 1f) else 0f

    val qSummary = remember(
        settings.downloadQuality,
        settings.downloadAllAudio,
        settings.downloadSubsMode,
        settings.downloadWorkerCount,
        settings.downloadWifiOnly,
        settings.localProxyFallbackEnabled
    ) {
        buildString {
            append(if (settings.downloadQuality == SitePrefs.DL_QUALITY_AUTO) "Auto" else settings.downloadQuality)
            append(" · ")
            append(if (settings.downloadAllAudio) "All Audio" else "Active Audio")
            append(" · ")
            append(
                when (settings.downloadSubsMode) {
                    SitePrefs.DL_SUBS_EN -> "Eng Subs"
                    SitePrefs.DL_SUBS_NONE -> "No Subs"
                    else -> "All Subs"
                }
            )
            append(" · ${DownloadSpeedTier.fromWorkerCount(settings.downloadWorkerCount).label}")
            if (settings.downloadWifiOnly) append(" · Wi-Fi")
            if (settings.localProxyFallbackEnabled) append(" · Proxy")
        }
    }

    // Storage & Download Options Overview Card
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(surfaceTileBg)
            .border(1.dp, ObsidianBorder, RoundedCornerShape(12.dp))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "OFFLINE LIBRARY",
                        color = TextMuted,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${formatBytes(savedBytes)} · ${completedEpisodes.size} ${if (completedEpisodes.size == 1) "ep" else "eps"}",
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                if (completedEpisodes.isNotEmpty() || episodeDownloads.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(DangerRed.copy(alpha = 0.13f))
                            .border(1.dp, DangerRed.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                            .clickable { showClearAllConfirm = true }
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "Clear all",
                            color = DangerRed,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            if (totalStorageBytes > 0L) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(CircleShape)
                            .background(ObsidianCard)
                    ) {
                        if (savedRatio > 0f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .weight(savedRatio.coerceAtLeast(0.02f))
                                    .background(LimeAccent)
                            )
                        }
                        val cacheRatio = (1f - savedRatio).coerceIn(0f, 1f)
                        if (cacheRatio > 0.005f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .weight(cacheRatio.coerceAtLeast(0.02f))
                                    .background(Color(0xFF38BDF8))
                            )
                        }
                    }
                    if (hlsCacheBytes > 0L) {
                        Text(
                            text = "Saved ${formatBytes(savedBytes)} · Stream cache ${formatBytes(hlsCacheBytes)}",
                            color = TextMuted,
                            fontSize = 10.5.sp
                        )
                    }
                }
            }
        }
        ReDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showDownloadOptionsSheet = true }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(ObsidianCard),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Outlined.Tune, contentDescription = null, tint = LimeAccent, modifier = Modifier.size(15.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Download Options", color = TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                Text(qSummary, color = TextMuted, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = TextMuted, modifier = Modifier.size(17.dp))
        }
    }

    // Segmented Library / Queue Switcher (deduplicated by episodeKey)
    val dedupedDownloadQueue = remember(downloadQueue) { downloadQueue.distinctBy { it.episodeKey } }
    SavedQueuePillBar(
        downloadProgressFlow = state.downloadProgressFlow,
        dedupedDownloadQueue = dedupedDownloadQueue,
        completedCount = completedEpisodes.size,
        isQueuePaused = isQueuePaused,
        savedSubTab = savedSubTab,
        onSelectSubTab = { savedSubTab = it }
    )

    if (savedSubTab == 1) {
        // ======================================================
        // QUEUE MANAGER VIEW (isolated progress collector leaf!)
        // ======================================================
        val downloadProgressMap by state.downloadProgressFlow.collectAsState()
        if (dedupedDownloadQueue.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(surfaceTileBg)
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(12.dp))
                    .padding(vertical = 26.dp, horizontal = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Outlined.Download, contentDescription = null, tint = TextMuted, modifier = Modifier.size(26.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("Download queue is empty", color = TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = "Tap the download icon on any episode or long-press an episode tile to queue.",
                        color = TextMuted,
                        fontSize = 11.5.sp
                    )
                }
            }
        } else {
            // Queue Toolbar
            val failedQueueCount = remember(dedupedDownloadQueue) {
                dedupedDownloadQueue.count { it.status == DownloadStatus.FAILED }
            }
            val activeQueueCount = dedupedDownloadQueue.count { q ->
                val lv = downloadProgressMap[q.episodeKey]
                val st = when {
                    q.status == DownloadStatus.PAUSED -> DownloadStatus.PAUSED
                    q.status == DownloadStatus.FAILED -> DownloadStatus.FAILED
                    lv?.status == DownloadStatus.PACKING_MKV -> DownloadStatus.PACKING_MKV
                    lv?.status == DownloadStatus.DOWNLOADING -> DownloadStatus.DOWNLOADING
                    else -> q.status
                }
                st == DownloadStatus.DOWNLOADING || st == DownloadStatus.PACKING_MKV
            }
            val queueHeadline = when {
                isQueuePaused -> "Paused · ${downloadQueue.size} in queue"
                activeQueueCount > 0 -> "Downloading $activeQueueCount of ${downloadQueue.size}"
                failedQueueCount > 0 && failedQueueCount == downloadQueue.size -> "$failedQueueCount failed"
                else -> "${downloadQueue.size} queued"
            }
            val headlineColor = when {
                isQueuePaused -> Color(0xFFFACC15)
                activeQueueCount > 0 -> LimeAccent
                failedQueueCount == downloadQueue.size -> DangerRed
                else -> TextPrimary
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(surfaceTileBg)
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = queueHeadline,
                    color = headlineColor,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (failedQueueCount > 0) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(LimeAccent.copy(alpha = 0.16f))
                                .border(1.dp, LimeAccent.copy(alpha = 0.35f), RoundedCornerShape(7.dp))
                                .clickable { onRetryAllFailed() }
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "Retry Failed", tint = LimeAccent, modifier = Modifier.size(13.dp))
                            Text("Retry", color = LimeAccent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (isQueuePaused) LimeAccent else ObsidianCard)
                            .border(1.dp, if (isQueuePaused) LimeAccent else ObsidianBorder, RoundedCornerShape(7.dp))
                            .clickable { onPauseResumeQueue() }
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = if (isQueuePaused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                            contentDescription = if (isQueuePaused) "Resume All" else "Pause All",
                            tint = if (isQueuePaused) Color(0xFF050802) else TextPrimary,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = if (isQueuePaused) "Resume" else "Pause",
                            color = if (isQueuePaused) Color(0xFF050802) else TextPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(DangerRed.copy(alpha = 0.14f))
                            .clickable { onClearQueue() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Clear Queue", tint = DangerRed, modifier = Modifier.size(15.dp))
                    }
                }
            }

            // Queue Items (Parent-owned smooth GPU drag-to-reorder, zero mid-drag disk writes)
            val queueByKey = remember(dedupedDownloadQueue) {
                dedupedDownloadQueue.associateBy { it.episodeKey }
            }
            val queueReorderState = rememberVerticalDragReorderState(
                remember(dedupedDownloadQueue) { dedupedDownloadQueue.map { it.episodeKey } }
            )
            val queueItemSpacingPx = with(LocalDensity.current) { 8.dp.toPx() }
            val queueDefaultRowPx = with(LocalDensity.current) { 74.dp.toPx() }
            val orderedQueueItems = queueReorderState.workingKeys.mapNotNull { queueByKey[it] }
            val firstNonActiveQueueIdx = orderedQueueItems.indexOfFirst { item ->
                val lv = downloadProgressMap[item.episodeKey]
                val st = when {
                    item.status == DownloadStatus.PAUSED -> DownloadStatus.PAUSED
                    item.status == DownloadStatus.FAILED -> DownloadStatus.FAILED
                    lv?.status == DownloadStatus.PACKING_MKV -> DownloadStatus.PACKING_MKV
                    lv?.status == DownloadStatus.DOWNLOADING -> DownloadStatus.DOWNLOADING
                    else -> item.status
                }
                st != DownloadStatus.DOWNLOADING && st != DownloadStatus.PACKING_MKV
            }.let { if (it < 0) orderedQueueItems.size else it }

            orderedQueueItems.forEachIndexed { qIdx, qItem ->
                key(qItem.episodeKey) {
                val live = downloadProgressMap[qItem.episodeKey]
                val effectiveStatus = when {
                    qItem.status == DownloadStatus.PAUSED -> DownloadStatus.PAUSED
                    qItem.status == DownloadStatus.FAILED -> DownloadStatus.FAILED
                    live?.status == DownloadStatus.PACKING_MKV -> DownloadStatus.PACKING_MKV
                    live?.status == DownloadStatus.DOWNLOADING -> DownloadStatus.DOWNLOADING
                    else -> qItem.status
                }
                val isActive = effectiveStatus == DownloadStatus.DOWNLOADING || effectiveStatus == DownloadStatus.PACKING_MKV
                val rawProg = (live?.progress ?: 0f).coerceIn(0f, 1f)
                val animProg by animateFloatAsState(
                    targetValue = rawProg,
                    animationSpec = tween(220),
                    label = "queue_prog_${qItem.episodeKey}"
                )
                val pct = (rawProg * 100).toInt()
                val dlBytes = live?.downloadedBytes ?: 0L
                val totBytes = live?.totalBytes ?: 0L
                val spd = live?.speedBytesPerSec ?: 0L
                val etaSec = live?.etaSeconds ?: -1L
                val spdStr = when {
                    spd > 1024L * 1024L -> String.format("%.1f MB/s", spd / (1024.0 * 1024.0))
                    spd > 1024L -> String.format("%.0f KB/s", spd / 1024.0)
                    else -> ""
                }
                val etaStr = formatEta(etaSec)
                val sizeTelemetry = when {
                    dlBytes > 0L && totBytes > 0L -> "${formatBytes(dlBytes)} / ${formatBytes(totBytes)} · $pct%"
                    dlBytes > 0L && (live?.totalSegments ?: 0) > 0 -> "${formatBytes(dlBytes)} · ${live?.fetchedSegments ?: 0}/${live?.totalSegments} segs · $pct%"
                                        dlBytes > 0L -> "${formatBytes(dlBytes)} · $pct%"
                    (live?.totalSegments ?: 0) > 0 && (live?.fetchedSegments ?: 0) > 0 -> "${live?.fetchedSegments}/${live?.totalSegments} segs · $pct%"
                    isActive -> "Resolving stream…"
                    else -> ""
                }

                val isDraggingCard = queueReorderState.draggingKey == qItem.episodeKey
                val cardDragOffsetY = if (isDraggingCard) queueReorderState.dragOffsetY else 0f
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .zIndex(if (isDraggingCard) 3f else 0f)
                        .onGloballyPositioned { coords ->
                            queueReorderState.recordItemHeight(qItem.episodeKey, coords.size.height.toFloat())
                        }
                        .graphicsLayer {
                            translationY = cardDragOffsetY
                            scaleX = if (isDraggingCard) 1.02f else 1f
                            scaleY = if (isDraggingCard) 1.02f else 1f
                            shadowElevation = if (isDraggingCard) 14f else 0f
                        }
                        .clip(RoundedCornerShape(if (isActive) 12.dp else 10.dp))
                        .background(if (isDraggingCard) Color(0xE810141C) else surfaceTileBg)
                        .border(
                            1.dp,
                            when {
                                isDraggingCard -> LimeAccent.copy(alpha = 0.78f)
                                isActive -> LimeAccent.copy(alpha = 0.42f)
                                effectiveStatus == DownloadStatus.FAILED -> DangerRed.copy(alpha = 0.35f)
                                else -> ObsidianBorder
                            },
                            RoundedCornerShape(if (isActive) 12.dp else 10.dp)
                        )
                        .padding(horizontal = 10.dp, vertical = if (isActive) 10.dp else 8.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        if (orderedQueueItems.size > 1 && effectiveStatus == DownloadStatus.QUEUED) {
                            ReDragHandle(
                                itemKey = qItem.episodeKey,
                                isDragging = isDraggingCard,
                                onDragStart = {
                                    queueReorderState.startDrag(
                                        key = qItem.episodeKey,
                                        minIndex = firstNonActiveQueueIdx,
                                        itemSpacingPx = queueItemSpacingPx
                                    )
                                },
                                onDragDelta = { dy ->
                                    queueReorderState.onDragDelta(
                                        key = qItem.episodeKey,
                                        dy = dy,
                                        defaultItemHeightPx = queueDefaultRowPx
                                    )
                                },
                                onDragEnd = {
                                    val committed = queueReorderState.endDrag()
                                    onReorderQueueKeys(committed)
                                }
                            )
                        }
                        AsyncRemoteImage(
                            url = qItem.posterUrl,
                            fallbackText = qItem.title.ifBlank { qItem.slug },
                            shape = RoundedCornerShape(7.dp),
                            modifier = Modifier.size(
                                width = if (isActive) 40.dp else 34.dp,
                                height = if (isActive) 54.dp else 46.dp
                            )
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = qItem.title.ifBlank { qItem.slug },
                                color = TextPrimary,
                                fontSize = if (isActive) 13.sp else 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(LimeAccent.copy(alpha = 0.16f))
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                ) {
                                    Text(
                                        text = "EP ${qItem.ep}",
                                        color = LimeAccent,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(
                                    text = "${qItem.lang.uppercase()} · ${qItem.server}",
                                    color = TextMuted,
                                    fontSize = 10.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (!isActive) {
                                val subStatus = when (effectiveStatus) {
                                    DownloadStatus.PAUSED -> when {
                                        dlBytes > 0L && totBytes > 0L -> "Paused · ${formatBytes(dlBytes)} / ${formatBytes(totBytes)}"
                                        dlBytes > 0L -> "Paused · ${formatBytes(dlBytes)}"
                                        pct > 0 -> "Paused · $pct%"
                                        else -> "Paused"
                                    }
                                    DownloadStatus.FAILED -> "Failed"
                                    else -> "Queued"
                                }
                                val subColor = when (effectiveStatus) {
                                    DownloadStatus.PAUSED -> Color(0xFFFACC15)
                                    DownloadStatus.FAILED -> DangerRed
                                    else -> TextMuted
                                }
                                Text(
                                    text = subStatus,
                                    color = subColor,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {

                            when (effectiveStatus) {
                                DownloadStatus.FAILED -> {
                                    Box(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(RoundedCornerShape(7.dp))
                                            .background(LimeAccent.copy(alpha = 0.16f))
                                            .clickable { onRetryEpisode(qItem.episodeKey) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Outlined.Refresh, contentDescription = "Retry", tint = LimeAccent, modifier = Modifier.size(15.dp))
                                    }
                                }
                                DownloadStatus.PAUSED -> {
                                    Box(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(RoundedCornerShape(7.dp))
                                            .background(LimeAccent.copy(alpha = 0.18f))
                                            .clickable { onResumeEpisode(qItem.episodeKey) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Outlined.PlayArrow, contentDescription = "Resume", tint = LimeAccent, modifier = Modifier.size(16.dp))
                                    }
                                }
                                else -> {
                                    Box(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(RoundedCornerShape(7.dp))
                                            .background(ObsidianCard)
                                            .clickable { onPauseEpisode(qItem.episodeKey) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Outlined.Pause, contentDescription = "Pause", tint = TextPrimary, modifier = Modifier.size(15.dp))
                                    }
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(DangerRed.copy(alpha = 0.14f))
                                    .clickable { onCancelDownload(qItem.episodeKey) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Outlined.Close, contentDescription = "Cancel", tint = DangerRed, modifier = Modifier.size(15.dp))
                            }
                        }
                    }

                    if (isActive) {
                        LinearProgressIndicator(
                            progress = { animProg },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(CircleShape),
                            color = LimeAccent,
                            trackColor = ObsidianCard
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = sizeTelemetry,
                                color = TextPrimary,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium
                            )
                            val stageTxt = live?.stageLabel?.takeIf { it.isNotBlank() }
                            val rightTelemetry = when {
                                effectiveStatus == DownloadStatus.PACKING_MKV -> stageTxt ?: "Packing MKV…"
                                stageTxt != null && !stageTxt.startsWith("Downloading video") -> stageTxt
                                spdStr.isNotEmpty() && etaStr.isNotEmpty() -> "$spdStr · $etaStr"
                                spdStr.isNotEmpty() -> spdStr
                                stageTxt != null -> stageTxt
                                else -> "Connecting…"
                            }
                            Text(
                                text = rightTelemetry,
                                color = if (effectiveStatus == DownloadStatus.PACKING_MKV) LimeAccent else TextMuted,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    } else if (effectiveStatus == DownloadStatus.PAUSED && rawProg > 0.01f) {
                        LinearProgressIndicator(
                            progress = { rawProg },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(CircleShape),
                            color = Color(0xFFFACC15).copy(alpha = 0.7f),
                            trackColor = ObsidianCard
                        )
                    } else if (effectiveStatus == DownloadStatus.FAILED) {
                        val errMsg = qItem.errorMessage ?: live?.errorMessage
                        if (!errMsg.isNullOrBlank()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(DangerRed.copy(alpha = 0.10f))
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = errMsg,
                                    color = DangerRed,
                                    fontSize = 10.5.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
                }
            }
        }
    } else {
        // ======================================================
        // SAVED LIBRARY VIEW (Completed playable episodes only)
        // ======================================================
        if (completedEpisodes.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(surfaceTileBg)
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(12.dp))
                    .padding(vertical = 26.dp, horizontal = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Outlined.Download, contentDescription = null, tint = TextMuted, modifier = Modifier.size(26.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("No saved episodes yet", color = TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = "Completed offline downloads appear here, grouped by anime.",
                        color = TextMuted,
                        fontSize = 11.5.sp
                    )
                    if (downloadQueue.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(LimeAccent.copy(alpha = 0.16f))
                                .border(1.dp, LimeAccent.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                                .clickable { savedSubTab = 1 }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "View Active Queue (${downloadQueue.size})",
                                color = LimeAccent,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        } else {
            val grouped = remember(completedEpisodes) {
                completedEpisodes.groupBy { it.title.ifBlank { it.slug } }
            }
            grouped.forEach { (animeTitle, eps) ->
                val isExpanded = expandedAnime[animeTitle] ?: false
                val groupBytes = eps.sumOf { it.totalBytes }
                val posterUrl = eps.firstOrNull { it.posterUrl.isNotBlank() }?.posterUrl.orEmpty()
                val langsLabel = eps.map { it.lang.uppercase() }.distinct().joinToString(" / ")

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(surfaceTileBg)
                        .border(1.dp, ObsidianBorder, RoundedCornerShape(12.dp))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { expandedAnime[animeTitle] = !isExpanded }
                            .padding(11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncRemoteImage(
                            url = posterUrl,
                            fallbackText = animeTitle,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.size(width = 46.dp, height = 64.dp)
                        )
                        Spacer(Modifier.width(11.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = animeTitle,
                                color = TextPrimary,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "${eps.size} ${if (eps.size == 1) "ep" else "eps"}",
                                    color = LimeAccent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text("·", color = TextMuted, fontSize = 11.sp)
                                Text(
                                    text = formatBytes(groupBytes),
                                    color = TextPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                if (langsLabel.isNotBlank()) {
                                    Text("·", color = TextMuted, fontSize = 11.sp)
                                    Text(
                                        text = langsLabel,
                                        color = TextMuted,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                        Icon(
                            imageVector = if (isExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = "Expand",
                            tint = TextMuted,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    AnimatedVisibility(visible = isExpanded) {
                        Column(Modifier.fillMaxWidth()) {
                            val sortedEps = remember(eps) {
                                eps.sortedWith(compareBy({ it.ep.toDoubleOrNull() ?: Double.MAX_VALUE }, { it.ep }))
                            }
                            sortedEps.forEach { item ->
                                ReDivider()
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onPlayOfflineEpisode(item) }
                                        .padding(horizontal = 11.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(LimeAccent.copy(alpha = 0.16f))
                                                .padding(horizontal = 7.dp, vertical = 3.dp)
                                        ) {
                                            Text(
                                                text = "EP ${item.ep}",
                                                color = LimeAccent,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                            Text(
                                                text = formatBytes(item.totalBytes),
                                                color = TextPrimary,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1
                                            )
                                            Text(
                                                text = "${item.lang.uppercase()} · ${item.server}",
                                                color = TextMuted,
                                                fontSize = 10.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(32.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(ObsidianCard)
                                                .clickable { onExportDownload(item.episodeKey) },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Outlined.IosShare, contentDescription = "Export", tint = LimeAccent, modifier = Modifier.size(16.dp))
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(32.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(LimeAccent)
                                                .clickable { onPlayOfflineEpisode(item) },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Outlined.PlayArrow, contentDescription = "Play Offline", tint = Color(0xFF050802), modifier = Modifier.size(18.dp))
                                        }
                                        if (item.watchUrl.startsWith("https://")) {
                                            Box(
                                                modifier = Modifier
                                                    .height(32.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(ObsidianCard)
                                                    .border(1.dp, CyanAccent.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                                                    .clickable { onWatchDownload(item.watchUrl) }
                                                    .padding(horizontal = 8.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text("XP", color = CyanAccent, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                                            }
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(32.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(ObsidianCard)
                                                .clickable { pendingDeleteDownload = item },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete", tint = TextMuted, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

}

@Composable
internal fun DownloadOptionsSubPage(
    settings: AppSettings,
    onUpdateDownloadOptions: (String?, String?, String?, Boolean?, Int?, Boolean?, Boolean?, Boolean?) -> Unit,
    onToggleLocalProxyFallback: (Boolean) -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(ObsidianCard)
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(10.dp))
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "Back",
                    tint = TextPrimary,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Download Options",
                    color = TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Quality, audio tracks, subtitles & queue behavior",
                    color = TextMuted,
                    fontSize = 11.5.sp
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Card 1: Media Quality & Audio
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(ObsidianCard)
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "VIDEO & AUDIO",
                    color = TextMuted,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Default Video Quality", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    UnifiedSegmentedTrack(
                        options = listOf(
                            SitePrefs.DL_QUALITY_AUTO to "Auto",
                            SitePrefs.DL_QUALITY_1080 to "1080p",
                            SitePrefs.DL_QUALITY_720 to "720p",
                            SitePrefs.DL_QUALITY_480 to "480p",
                            SitePrefs.DL_QUALITY_360 to "360p"
                        ),
                        selectedKey = settings.downloadQuality,
                        onSelect = { key -> onUpdateDownloadOptions(key, null, null, null, null, null, null, null) }
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Preferred Batch Audio", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    UnifiedSegmentedTrack(
                        options = listOf(
                            SitePrefs.DL_LANG_FOLLOW to "Follow",
                            SitePrefs.DL_LANG_SUB to "Sub",
                            SitePrefs.DL_LANG_DUB to "Dub"
                        ),
                        selectedKey = settings.downloadLangPref,
                        onSelect = { key -> onUpdateDownloadOptions(null, key, null, null, null, null, null, null) }
                    )
                }
                ReDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text("Download All Audio Tracks", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Embed every available Japanese & Dub track inside the MKV for offline switching",
                            color = TextMuted,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                    }
                    ReSwitch(
                        checked = settings.downloadAllAudio,
                        onCheckedChange = { onUpdateDownloadOptions(null, null, null, null, null, it, null, null) }
                    )
                }
                ReDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("OkHttp Fallback", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Retry failed Built-In HLS fetches via the direct OkHttp HTTP/2 fallback client",
                            color = TextMuted,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                    }
                    ReSwitch(
                        checked = settings.localProxyFallbackEnabled,
                        onCheckedChange = onToggleLocalProxyFallback
                    )
                }
            }

            // Card 2: Subtitles & Offline Extras
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(ObsidianCard)
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "SUBTITLES & EXTRAS",
                    color = TextMuted,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Subtitles to Embed", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    UnifiedSegmentedTrack(
                        options = listOf(
                            SitePrefs.DL_SUBS_ALL to "All",
                            SitePrefs.DL_SUBS_EN to "English",
                            SitePrefs.DL_SUBS_NONE to "None"
                        ),
                        selectedKey = settings.downloadSubsMode,
                        onSelect = { key -> onUpdateDownloadOptions(null, null, key, null, null, null, null, null) }
                    )
                }
                ReDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text("Cache Offline Extras", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Save episode thumbnails, comments & anime info for offline viewing",
                            color = TextMuted,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                    }
                    ReSwitch(
                        checked = settings.downloadCacheExtras,
                        onCheckedChange = { onUpdateDownloadOptions(null, null, null, null, null, null, null, it) }
                    )
                }
            }

            // Card 3: Speed, Network & Storage
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(ObsidianCard)
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "SPEED, NETWORK & STORAGE",
                    color = TextMuted,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val activeSpeedTier = DownloadSpeedTier.fromWorkerCount(settings.downloadWorkerCount)
                    Text("Download Speed", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(DownloadSpeedTier.NORMAL, DownloadSpeedTier.FAST, DownloadSpeedTier.MAX).forEach { tier ->
                            ReSegmentPill(
                                text = tier.label,
                                selected = activeSpeedTier == tier,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    onUpdateDownloadOptions(null, null, null, null, tier.workerValue, null, null, null)
                                }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(DownloadSpeedTier.TURBO, DownloadSpeedTier.TURBO_MAX).forEach { tier ->
                            ReSegmentPill(
                                text = tier.label,
                                selected = activeSpeedTier == tier,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    onUpdateDownloadOptions(null, null, null, null, tier.workerValue, null, null, null)
                                }
                            )
                        }
                    }
                    Text(
                        text = activeSpeedTier.description,
                        color = TextMuted,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )
                }
                ReDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text("Wi-Fi Only Downloads", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Auto-pause active downloads on mobile data and resume when Wi-Fi reconnects",
                            color = TextMuted,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                    }
                    ReSwitch(
                        checked = settings.downloadWifiOnly,
                        onCheckedChange = { onUpdateDownloadOptions(null, null, null, it, null, null, null, null) }
                    )
                }
                ReDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text("Auto-Delete Watched Episodes", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Automatically remove offline episodes after watching 90% or more",
                            color = TextMuted,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                    }
                    ReSwitch(
                        checked = settings.downloadAutoDeleteWatched,
                        onCheckedChange = { onUpdateDownloadOptions(null, null, null, null, null, null, it, null) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SavedQueuePillBar(
    downloadProgressFlow: kotlinx.coroutines.flow.StateFlow<Map<String, DownloadProgressState>>,
    dedupedDownloadQueue: List<QueuedDownloadItem>,
    completedCount: Int,
    isQueuePaused: Boolean,
    savedSubTab: Int,
    onSelectSubTab: (Int) -> Unit
) {
    val downloadProgressMap by downloadProgressFlow.collectAsState()
    val failedQueueCount = remember(dedupedDownloadQueue) {
        dedupedDownloadQueue.count { it.status == DownloadStatus.FAILED }
    }
    val activeQueueCount = dedupedDownloadQueue.count { q ->
        val lv = downloadProgressMap[q.episodeKey]
        val st = when {
            q.status == DownloadStatus.PAUSED -> DownloadStatus.PAUSED
            q.status == DownloadStatus.FAILED -> DownloadStatus.FAILED
            lv?.status == DownloadStatus.PACKING_MKV -> DownloadStatus.PACKING_MKV
            lv?.status == DownloadStatus.DOWNLOADING -> DownloadStatus.DOWNLOADING
            else -> q.status
        }
        st == DownloadStatus.DOWNLOADING || st == DownloadStatus.PACKING_MKV
    }
    val queueBadgeColor = when {
        activeQueueCount > 0 -> LimeAccent
        isQueuePaused && dedupedDownloadQueue.isNotEmpty() -> Color(0xFFFACC15)
        failedQueueCount > 0 -> DangerRed
        savedSubTab == 1 -> LimeAccent
        else -> TextMuted
    }
    ReAnimeIconPillBar(
        items = listOf(
            "Library" to null,
            "Queue" to null
        ),
        selectedIndex = savedSubTab,
        onSelectIndex = onSelectSubTab,
        height = 38.dp,
        badges = listOf(
            completedCount to (if (savedSubTab == 0) LimeAccent else TextMuted),
            dedupedDownloadQueue.size to queueBadgeColor
        )
    )
}


