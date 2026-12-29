package com.obitoabyss.reanimex.ui

import com.obitoabyss.reanimex.ui.settings.*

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
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import android.view.Window

private object RemoteImageCache {
    val mem = LruCache<String, Bitmap>(40)
}

@Composable
internal fun AsyncRemoteImage(
    url: String,
    fallbackText: String,
    shape: Shape,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var bitmap by remember(url) { mutableStateOf(if (url.isNotBlank()) RemoteImageCache.mem.get(url) else null) }

    LaunchedEffect(url) {
        if (url.isBlank() || bitmap != null) return@LaunchedEffect
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(context.filesDir, "hls_persistent_cache/posters").apply { mkdirs() }
                val hash = MessageDigest.getInstance("SHA-256")
                    .digest(url.toByteArray(Charsets.UTF_8))
                    .joinToString("") { "%02x".format(it) }.take(24)
                val f = File(dir, "$hash.img")
                if (!f.exists() || f.length() == 0L) {
                    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 6000
                        readTimeout = 8000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "Mozilla/5.0")
                    }
                    try {
                        if (conn.responseCode in 200..299) {
                            conn.inputStream.use { inp ->
                                f.outputStream().use { out -> inp.copyTo(out) }
                            }
                        }
                    } finally {
                        conn.disconnect()
                    }
                }
                if (f.exists() && f.length() > 0L) BitmapFactory.decodeFile(f.absolutePath) else null
            }.getOrNull()
        }
        if (loaded != null) {
            RemoteImageCache.mem.put(url, loaded)
            bitmap = loaded
        }
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(ObsidianCard)
            .border(1.dp, ObsidianBorder, shape),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = fallbackText,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            val initials = fallbackText.trim().split(" ")
                .filter { it.isNotBlank() }
                .take(2)
                .joinToString("") { it.first().uppercase() }
                .ifBlank { "R" }
            Text(
                text = initials,
                color = TextMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    state: SettingsUiState,
    actions: SettingsActions
) {
    val settings = state.settings
    val episodeDownloads = state.episodeDownloads
    val downloadQueue = state.downloadQueue
    val debugEntries = state.debugEntries
    val statusMessage = state.statusMessage
    val isBusy = state.isBusy
    val multiProfileSupported = state.multiProfileSupported
    val onDismiss = actions.onDismiss
    val onUpdateFlags = actions.onUpdateFlags
    val onUpdatePipButtons = actions.onUpdatePipButtons
    val onClearAllDownloads = actions.onClearAllDownloads
    val onDeleteDownload = actions.onDeleteDownload
    val onCopyDebugLogs = actions.onCopyDebugLogs
    val onExportDebugLogFile = actions.onExportDebugLogFile
    val onToggleFullDebugMode = actions.onToggleFullDebugMode
    val onOpenDevToolsExporter = actions.onOpenDevToolsExporter
    val onClearDebugLogs = actions.onClearDebugLogs
    val onRefreshDebugLogs = actions.onRefreshDebugLogs
    val onSelectAccount = actions.onSelectAccount
    val onAddAccount = actions.onAddAccount
    val onRenameAccount = actions.onRenameAccount
    val onDeleteAccount = actions.onDeleteAccount
    val onUpdateDownloadOptions = actions.onUpdateDownloadOptions
    val onToggleLocalProxyFallback = actions.onToggleLocalProxyFallback
    val onToggleForceLocalProxyDebug = actions.onToggleForceLocalProxyDebug
    val onReloadPage = actions.onReloadPage
    val onGoHome = actions.onGoHome
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val blurUiActive = LocalBlurUiEnabled.current
    val dialogContainerBg = if (blurUiActive) Color(0xA6080A10) else Color(0xF2000000)
    val surfaceTileBg = if (blurUiActive) Color(0x52080A10) else Color(0xF2000000)
    val tabPagerState = rememberPagerState(initialPage = 0, pageCount = { 3 })
    val tabScope = rememberCoroutineScope()

    var showAddAccountField by remember { mutableStateOf(false) }
    var newAccountInput by remember { mutableStateOf("") }
    var pendingSwitchAccount by remember { mutableStateOf<com.obitoabyss.reanimex.data.AccountProfile?>(null) }
    var pendingDeleteAccount by remember { mutableStateOf<com.obitoabyss.reanimex.data.AccountProfile?>(null) }
    var renamingAccount by remember { mutableStateOf<com.obitoabyss.reanimex.data.AccountProfile?>(null) }
    var renameAccountInput by remember { mutableStateOf("") }
    var extRepoInput by remember(settings.extensionRepoUrl) { mutableStateOf(settings.extensionRepoUrl.ifBlank { SitePrefs.DEFAULT_EXTENSION_REPO_URL }) }
    var showHelperInfoDialog by remember { mutableStateOf(false) }

    val openUrl: (String) -> Unit = { url ->
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    var showPipEditor by remember { mutableStateOf(false) }
    var showDownloadOptionsSheet by remember { mutableStateOf(false) }
    var showDeveloperSheet by remember { mutableStateOf(false) }
    var showAppLockSheet by remember { mutableStateOf(false) }
    var showClearAllConfirm by remember { mutableStateOf(false) }
    var pendingDeleteDownload by remember { mutableStateOf<EpisodeDownloadMeta?>(null) }
    val sheetScope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dismissThresholdPx = with(density) { 150.dp.toPx() }
    val sheetOffsetY = remember { Animatable(with(density) { 360.dp.toPx() }) }
    val scrimAlpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        sheetScope.launch { scrimAlpha.animateTo(1f, tween(220)) }
        sheetOffsetY.animateTo(0f, spring(dampingRatio = 0.84f, stiffness = 420f))
    }

    var isDismissing by remember { mutableStateOf(false) }
    val animateDismiss: () -> Unit = {
        if (!isDismissing) {
            isDismissing = true
            sheetScope.launch {
                try {
                    launch { scrimAlpha.animateTo(0f, tween(180)) }
                    sheetOffsetY.animateTo(with(density) { 640.dp.toPx() }, tween(200))
                } finally {
                    onDismiss()
                }
            }
        }
    }

    BackHandler(enabled = showPipEditor || showDownloadOptionsSheet) {
        if (showDownloadOptionsSheet) showDownloadOptionsSheet = false
        else showPipEditor = false
    }

    if (showHelperInfoDialog) {
        ReGlassDialog(onDismissRequest = { showHelperInfoDialog = false }) {
            Text(
                "About Download Helper",
                color = TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Download Helper uses the open-source Aniyomi Re:ANIME extension maintained by the Yuzono repository (github.com/yuzono/anime-extensions).",
                    fontSize = 12.5.sp,
                    color = TextPrimary
                )
                Text(
                    "• Not installed by default: nothing is downloaded until you tap Install.\n" +
                        "• App Sandbox: installed privately inside Re:anime X (no separate Android app icon or system installer prompt).\n" +
                        "• Automatic updates: checks Yuzono's index.min.json so you can update the helper independently without waiting for a new Re:anime X release.",
                    fontSize = 12.sp,
                    color = TextMuted
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = {
                    showHelperInfoDialog = false
                    openUrl(SitePrefs.YUZONO_REPO_GITHUB_URL)
                }) {
                    Text("View Yuzono Repo", color = TextPrimary)
                }
                TextButton(onClick = { showHelperInfoDialog = false }) {
                    Text("Got it", color = LimeAccent, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    if (showClearAllConfirm) {
        ReConfirmDialog(
            title = "Delete all saved episodes?",
            message = "This permanently removes all offline episodes and cached streams from your device.",
            confirmText = "Delete All",
            destructive = true,
            icon = Icons.Outlined.DeleteOutline,
            onConfirm = {
                showClearAllConfirm = false
                onClearAllDownloads()
            },
            onDismiss = { showClearAllConfirm = false }
        )
    }
    pendingDeleteDownload?.let { targetEp ->
        val epTitle = targetEp.title.ifBlank { targetEp.slug }
        ReConfirmDialog(
            title = "Delete Episode ${targetEp.ep}?",
            message = "Remove $epTitle · Episode ${targetEp.ep} (${formatBytes(targetEp.totalBytes)}) from offline storage?",
            confirmText = "Delete",
            destructive = true,
            icon = Icons.Outlined.DeleteOutline,
            onConfirm = {
                pendingDeleteDownload = null
                onDeleteDownload(targetEp.episodeKey)
            },
            onDismiss = { pendingDeleteDownload = null }
        )
    }

    pendingSwitchAccount?.let { acc ->
        ReGlassDialog(onDismissRequest = { pendingSwitchAccount = null }) {
            Text("Switch account?", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "Switch to '${acc.displayName()}'? The current page will reload with that account's session.",
                color = TextMuted,
                fontSize = 13.sp
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { pendingSwitchAccount = null }) { Text("Cancel", color = TextMuted) }
                TextButton(onClick = {
                    val targetId = acc.id
                    pendingSwitchAccount = null
                    onSelectAccount(targetId)
                }) { Text("Switch", color = LimeAccent, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
    pendingDeleteAccount?.let { acc ->
        ReGlassDialog(onDismissRequest = { pendingDeleteAccount = null }) {
            Text("Remove account?", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "Remove '${acc.displayName()}'? Its saved login session and cookies will be cleared.",
                color = TextMuted,
                fontSize = 13.sp
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { pendingDeleteAccount = null }) { Text("Cancel", color = TextMuted) }
                TextButton(onClick = {
                    val targetId = acc.id
                    pendingDeleteAccount = null
                    onDeleteAccount(targetId)
                }) { Text("Remove", color = Color(0xFFF87171), fontWeight = FontWeight.SemiBold) }
            }
        }
    }
    renamingAccount?.let { acc ->
        ReGlassDialog(onDismissRequest = { renamingAccount = null }) {
            Text("Rename account", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            ReInput(
                value = renameAccountInput,
                onValueChange = { renameAccountInput = it.take(24) },
                placeholder = "Account name",
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { renamingAccount = null }) { Text("Cancel", color = TextMuted) }
                TextButton(onClick = {
                    val trimmed = renameAccountInput.trim()
                    val targetId = acc.id
                    if (trimmed.isNotBlank()) {
                        renamingAccount = null
                        onRenameAccount(targetId, trimmed)
                    }
                }) { Text("Save", color = LimeAccent, fontWeight = FontWeight.SemiBold) }
            }
        }
    }

    val sheetShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    val sheetBackdrop = LocalSheetBackdropBitmap.current
    val useLiveWindowBlur = blurUiActive && rememberLiveWindowBlurAvailable()

    val sheetBody: @Composable (Modifier) -> Unit = { bodyMod ->
        Box(modifier = bodyMod) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        when {
                            useLiveWindowBlur -> Color.Transparent
                            blurUiActive -> Color(0x9606080C)
                            else -> Color(0xF2000000)
                        }
                    )
            )
            val sheetNestedScroll = remember(dismissThresholdPx) {
                object : NestedScrollConnection {
                    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                        val dy = available.y
                        if (dy < 0f && sheetOffsetY.value > 0f) {
                            val next = (sheetOffsetY.value + dy).coerceAtLeast(0f)
                            val consumed = next - sheetOffsetY.value
                            sheetScope.launch { sheetOffsetY.snapTo(next) }
                            return Offset(0f, consumed)
                        }
                        return Offset.Zero
                    }
                    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                        val dy = available.y
                        if (dy > 0f && source == NestedScrollSource.UserInput) {
                            val next = (sheetOffsetY.value + dy).coerceAtLeast(0f)
                            sheetScope.launch { sheetOffsetY.snapTo(next) }
                            return Offset(0f, dy)
                        }
                        return Offset.Zero
                    }
                    override suspend fun onPreFling(available: Velocity): Velocity {
                        if (sheetOffsetY.value > dismissThresholdPx || (sheetOffsetY.value > 40f && available.y > 900f)) {
                            animateDismiss()
                            return available
                        } else if (sheetOffsetY.value != 0f) {
                            sheetScope.launch {
                                sheetOffsetY.animateTo(0f, spring(dampingRatio = 0.78f, stiffness = 420f))
                            }
                            return available
                        }
                        return Velocity.Zero
                    }
                }
            }
            Column(modifier = Modifier.fillMaxSize().padding(bottom = if (useLiveWindowBlur) 20.dp else 0.dp).navigationBarsPadding().imePadding().nestedScroll(sheetNestedScroll)) {
                val sheetTopDragMod = Modifier.pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragEnd = {
                            if (sheetOffsetY.value > dismissThresholdPx) {
                                animateDismiss()
                            } else {
                                sheetScope.launch {
                                    sheetOffsetY.animateTo(0f, spring(dampingRatio = 0.78f, stiffness = 420f))
                                }
                            }
                        },
                        onDragCancel = {
                            sheetScope.launch {
                                sheetOffsetY.animateTo(0f, spring(dampingRatio = 0.78f, stiffness = 420f))
                            }
                        },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            val next = sheetOffsetY.value + if (sheetOffsetY.value < 0f && dragAmount < 0f) dragAmount * 0.28f else dragAmount
                            sheetScope.launch {
                                sheetOffsetY.snapTo(next.coerceAtLeast(-72f))
                            }
                        }
                    )
                }

                // Interactive Drag Handle Zone (grab & slide up/down smoothly, release past threshold to close!)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(sheetTopDragMod)
                        .padding(top = 10.dp, bottom = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(42.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(Color(0x4DFFFFFF))
                    )
                }
                val activeSubPage = when {
                    showPipEditor -> "pip"
                    showDownloadOptionsSheet -> "dl_options"
                    showDeveloperSheet -> "developer"
                    showAppLockSheet -> "applock"
                    else -> "main"
                }
                AnimatedContent(
                    targetState = activeSubPage,
                    label = "settings_subpage_transition",
                    modifier = Modifier.weight(1f)
                ) { subPage ->
                if (subPage == "pip") {
                    PipControlsEditorView(
                        activeButtons = settings.pipButtons,
                        onUpdateButtons = onUpdatePipButtons,
                        onBack = { showPipEditor = false }
                    )
                } else if (subPage == "dl_options") {
                    DownloadOptionsSubPage(
                        settings = settings,
                        onUpdateDownloadOptions = onUpdateDownloadOptions,
                        onToggleLocalProxyFallback = onToggleLocalProxyFallback,
                        onBack = { showDownloadOptionsSheet = false }
                    )
                } else if (subPage == "developer") {
                    DeveloperSubPage(
                        settings = settings,
                        debugEntries = debugEntries,
                        onUpdateFlags = onUpdateFlags,
                        onToggleFullDebugMode = onToggleFullDebugMode,
                        onToggleForceLocalProxyDebug = onToggleForceLocalProxyDebug,
                        onOpenDevToolsExporter = onOpenDevToolsExporter,
                        onExportDebugLogFile = onExportDebugLogFile,
                        onCopyDebugLogs = onCopyDebugLogs,
                        onClearDebugLogs = onClearDebugLogs,
                        onRefreshDebugLogs = onRefreshDebugLogs,
                        onBack = { showDeveloperSheet = false }
                    )
                } else if (subPage == "applock") {
                    AppLockSubPage(
                        settings = settings,
                        onUpdateAppLock = actions.onUpdateAppLock,
                        onBack = { showAppLockSheet = false }
                    )
                } else Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxSize()
                ) {
            // ── Draggable Top Chrome (Header + Accounts + Tab Bar) ─────────────
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).then(sheetTopDragMod)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Re:anime X",
                        color = TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(ObsidianCard)
                            .border(1.dp, ObsidianBorder, RoundedCornerShape(5.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "v${BuildConfig.VERSION_NAME}",
                            color = LimeAccent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    IconButton(onClick = onGoHome, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Outlined.Home, contentDescription = "Home", tint = TextMuted, modifier = Modifier.size(17.dp))
                    }
                    IconButton(onClick = onReloadPage, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Reload", tint = TextMuted, modifier = Modifier.size(17.dp))
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Outlined.Close, contentDescription = "Close", tint = TextMuted, modifier = Modifier.size(17.dp))
                    }
                }
            }

            // ── Top-Level Account Switcher (auto-detected PFP + username) ──────
            if (multiProfileSupported) {
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    settings.accounts.forEach { acc ->
                        val isActive = acc.id == settings.activeAccountId
                        val label = acc.displayName()
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isActive) Color(0x66161A22) else surfaceTileBg)
                                .border(
                                    1.dp,
                                    if (isActive) LimeAccent.copy(alpha = 0.65f) else ObsidianBorder,
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable {
                                    if (!isActive) pendingSwitchAccount = acc
                                }
                                .padding(start = 6.dp, end = 8.dp, top = 4.dp, bottom = 4.dp)
                        ) {
                            AsyncRemoteImage(
                                url = acc.avatarUrl,
                                fallbackText = label,
                                shape = CircleShape,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = label,
                                color = if (isActive) TextPrimary else TextMuted,
                                fontSize = 12.sp,
                                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1
                            )
                            Icon(
                                Icons.Outlined.Edit,
                                contentDescription = "Rename",
                                tint = TextMuted,
                                modifier = Modifier
                                    .size(13.dp)
                                    .clickable {
                                        renamingAccount = acc
                                        renameAccountInput = label
                                    }
                            )
                            if (acc.id != SitePrefs.DEFAULT_ACCOUNT_ID) {
                                Icon(
                                    Icons.Outlined.Close,
                                    contentDescription = "Remove",
                                    tint = TextMuted,
                                    modifier = Modifier
                                        .size(13.dp)
                                        .clickable { pendingDeleteAccount = acc }
                                )
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(surfaceTileBg)
                            .border(1.dp, ObsidianBorder, RoundedCornerShape(8.dp))
                            .clickable { showAddAccountField = !showAddAccountField },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (showAddAccountField) Icons.Outlined.Close else Icons.Outlined.Add,
                            contentDescription = "Add Account",
                            tint = TextMuted,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                AnimatedVisibility(visible = showAddAccountField) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ReInput(
                            value = newAccountInput,
                            onValueChange = { newAccountInput = it.take(24) },
                            placeholder = "Account name (optional)...",
                            modifier = Modifier.weight(1f)
                        )
                        ReButton(
                            text = "Add",
                            primary = true,
                            onClick = {
                                val nm = newAccountInput.trim().ifBlank { "Account ${settings.accounts.size + 1}" }
                                onAddAccount(nm)
                                newAccountInput = ""
                                showAddAccountField = false
                            }
                        )
                    }
                }
            }

            if (!statusMessage.isNullOrBlank()) {
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(surfaceTileBg)
                        .border(1.dp, LimeAccent.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(statusMessage, color = LimeAccent, fontSize = 11.5.sp)
                }
            }

            Spacer(Modifier.height(8.dp))

            // ── Playful Draggable 3-Tab Bar with Matching Icons + HorizontalPager Sync ──
            val tabs = listOf(
                Pair("Player", Icons.Outlined.PlayArrow),
                Pair("Saved", Icons.Outlined.Download),
                Pair("App", Icons.Outlined.Tune)
            )
            var isDraggingPill by remember { mutableStateOf(false) }
            var dragPillFraction by remember { mutableStateOf(0f) }
            val pillScale by animateFloatAsState(
                targetValue = if (isDraggingPill) 1.05f else 1f,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                label = "tabPillScale"
            )
            val densityLocal = LocalDensity.current

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(surfaceTileBg)
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(10.dp))
                    .padding(3.dp)
            ) {
                val tabWidthDp = maxWidth / 3
                val tabWidthPx = with(densityLocal) { tabWidthDp.toPx() }.coerceAtLeast(1f)

                // Draggable Active Sliding Pill Indicator (deferred into graphicsLayer)
                Box(
                    modifier = Modifier
                        .width(tabWidthDp)
                        .height(34.dp)
                        .graphicsLayer {
                            val livePos = if (isDraggingPill) {
                                dragPillFraction.coerceIn(0f, 2f)
                            } else {
                                (tabPagerState.currentPage + tabPagerState.currentPageOffsetFraction).coerceIn(0f, 2f)
                            }
                            translationX = tabWidthPx * livePos
                            scaleX = pillScale
                            scaleY = pillScale
                        }
                        .clip(RoundedCornerShape(7.dp))
                        .background(LimeAccent.copy(alpha = 0.15f))
                        .border(1.dp, LimeAccent.copy(alpha = 0.48f), RoundedCornerShape(7.dp))
                )

                val pillEdgeSlopPx = with(density) { 6.dp.toPx() }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .pointerInput(tabWidthPx) {
                            var startedOnActivePill = false
                            detectHorizontalDragGestures(
                                onDragStart = { startOffset ->
                                    val curFrac = (tabPagerState.currentPage + tabPagerState.currentPageOffsetFraction).coerceIn(0f, 2f)
                                    val pillLeft = curFrac * tabWidthPx - pillEdgeSlopPx
                                    val pillRight = (curFrac + 1f) * tabWidthPx + pillEdgeSlopPx
                                    if (startOffset.x in pillLeft..pillRight) {
                                        startedOnActivePill = true
                                        isDraggingPill = true
                                        dragPillFraction = curFrac
                                    } else {
                                        startedOnActivePill = false
                                        isDraggingPill = false
                                    }
                                },
                                onDragEnd = {
                                    if (startedOnActivePill) {
                                        val target = dragPillFraction.roundToInt().coerceIn(0, 2)
                                        startedOnActivePill = false
                                        isDraggingPill = false
                                        tabScope.launch { tabPagerState.animateScrollToPage(target) }
                                    }
                                },
                                onDragCancel = {
                                    startedOnActivePill = false
                                    isDraggingPill = false
                                },
                                onHorizontalDrag = { change, dragAmount ->
                                    if (!startedOnActivePill) return@detectHorizontalDragGestures
                                    change.consume()
                                    dragPillFraction = (dragPillFraction + (dragAmount / tabWidthPx)).coerceIn(0f, 2f)
                                }
                            )
                        },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    tabs.forEachIndexed { idx, (label, icon) ->
                        val active = (if (isDraggingPill) dragPillFraction else tabPagerState.currentPage.toFloat()).roundToInt().coerceIn(0, 2) == idx
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(7.dp))
                                .clickable {
                                    tabScope.launch { tabPagerState.animateScrollToPage(idx) }
                                },
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = if (active) LimeAccent else TextMuted,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = label,
                                color = if (active) LimeAccent else TextMuted,
                                fontSize = 11.5.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            }

            // ── Swipeable Tab Content (HorizontalPager preserves slide-down-to-close!) ──
            HorizontalPager(
                state = tabPagerState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) { page ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (page) {
                    // ==========================================================
                    // TAB 0: PLAYER
                    // ==========================================================
                    0 -> SettingsPlayerTab(
                        state = state,
                        actions = actions,
                        onOpenPipEditor = { showPipEditor = true }
                    )
                    1 -> SettingsSavedTab(
                        state = state,
                        actions = actions,
                        surfaceTileBg = surfaceTileBg,
                        onOpenDownloadOptions = { showDownloadOptionsSheet = true },
                        onOpenHelperInfo = { showHelperInfoDialog = true },
                        onRequestClearAll = { showClearAllConfirm = true },
                        onRequestDeleteDownload = { pendingDeleteDownload = it }
                    )
                    2 -> SettingsAppTab(
                        state = state,
                        actions = actions,
                        openUrl = openUrl,
                        onOpenDeveloper = { showDeveloperSheet = true },
                        onOpenAppLock = { showAppLockSheet = true }
                    )
                }
                Spacer(Modifier.height(18.dp))
            }
            }
                }
                }
            }
        }
    }

    if (useLiveWindowBlur) {
        val hostView = LocalView.current
        val cornerPx = with(density) { 20.dp.toPx() }
        val borderPx = with(density) { 1.dp.toPx() }.toInt().coerceAtLeast(1)
        val bottomHidePx = kotlin.math.ceil(cornerPx).toInt()
        val blurPx = with(density) { 26.dp.toPx() }.toInt().coerceIn(36, 76)
        val baseH = hostView.rootView.height.takeIf { it > 0 } ?: context.resources.displayMetrics.heightPixels
        val sheetH = (baseH * 0.88f).toInt().coerceAtLeast(320)
        var liveWindow by remember { mutableStateOf<Window?>(null) }

        LaunchedEffect(liveWindow, bottomHidePx) {
            val win = liveWindow ?: return@LaunchedEffect
            snapshotFlow { Pair(sheetOffsetY.value, scrimAlpha.value) }.collect { (offY, scrim) ->
                val lp = win.attributes
                lp.y = -bottomHidePx - offY.toInt()
                lp.dimAmount = (0.38f * scrim).coerceIn(0f, 0.42f)
                runCatching { win.attributes = lp }
            }
        }

        TranslucentBlurDialog(
            onDismissRequest = animateDismiss,
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            configureWindow = { win ->
                win.setFormat(PixelFormat.TRANSLUCENT)
                win.setBackgroundDrawable(
                    GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = cornerPx
                        setColor(0x6E06080C)
                        setStroke(borderPx, 0x33FFFFFF)
                    }
                )
                win.addFlags(
                    WindowManager.LayoutParams.FLAG_DIM_BEHIND or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                )
                win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    runCatching { win.setBackgroundBlurRadius(blurPx) }
                }
                val lp = win.attributes
                lp.gravity = Gravity.BOTTOM or Gravity.FILL_HORIZONTAL
                lp.width = WindowManager.LayoutParams.MATCH_PARENT
                lp.height = sheetH + bottomHidePx
                lp.y = -bottomHidePx - sheetOffsetY.value.toInt()
                lp.dimAmount = (0.38f * scrimAlpha.value).coerceIn(0f, 0.42f)
                win.attributes = lp
            },
            onWindowReady = { liveWindow = it }
        ) {
            sheetBody(Modifier.fillMaxSize())
        }
    } else {
        BoxWithConstraints(modifier = Modifier.fillMaxSize().blockUnderlyingTouchAndScroll()) {
            val winW = with(density) { maxWidth.toPx() }
            val winH = with(density) { maxHeight.toPx() }
            // Scrim outside the sheet (keeps exposed webpage 100% sharp & unblurred)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = scrimAlpha.value }
                    .background(Color(0x55000000))
                    .clickable(onClick = animateDismiss)
            )
            // In-window Draggable Frosted Glass Bottom Sheet (PixelCopy fallback)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .fillMaxHeight(0.88f)
                    .graphicsLayer { translationY = sheetOffsetY.value }
                    .clip(sheetShape)
                    .border(1.dp, if (blurUiActive) Color(0x33FFFFFF) else Color(0x24FFFFFF), sheetShape)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            ) {
                if (blurUiActive && sheetBackdrop != null) {
                    SheetBlurredBackdrop(
                        backdrop = sheetBackdrop,
                        windowWidthPx = winW,
                        windowHeightPx = winH
                    )
                }
                sheetBody(Modifier.fillMaxSize())
            }
        }
    }
}
