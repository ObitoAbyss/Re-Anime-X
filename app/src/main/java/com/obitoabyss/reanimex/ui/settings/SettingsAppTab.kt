package com.obitoabyss.reanimex.ui.settings

import android.content.Intent
import android.widget.Toast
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
import com.obitoabyss.reanimex.ui.ReAnimePillBar
import com.obitoabyss.reanimex.ui.ReButton
import com.obitoabyss.reanimex.ui.ReConfirmDialog
import com.obitoabyss.reanimex.ui.ReDivider
import com.obitoabyss.reanimex.ui.ReDragHandle
import com.obitoabyss.reanimex.ui.ReInput
import com.obitoabyss.reanimex.ui.ReSection
import com.obitoabyss.reanimex.ui.ReSegmentPill
import com.obitoabyss.reanimex.ui.ReSwitch
import com.obitoabyss.reanimex.ui.ReToggleRow
import com.obitoabyss.reanimex.ui.rememberVerticalDragReorderState
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation

@Composable
internal fun SettingsAppTab(
    state: SettingsUiState,
    actions: SettingsActions,
    openUrl: (String) -> Unit,
    onOpenDeveloper: () -> Unit,
    onOpenAppLock: () -> Unit
) {
    val settings = state.settings
    val discordRpcState = state.discordRpcState
    val discordRpcStatusText = state.discordRpcStatusText
    val isCheckingUpdate = state.isCheckingUpdate
    val isBusy = state.isBusy
    val debugEntries = state.debugEntries

    val onOpenDiscordRpcSettings = actions.onOpenDiscordRpcSettings
    val onSelectDomain = actions.onSelectDomain
    val onRemoveCustomDomain = actions.onRemoveCustomDomain
    val onUpdateChannel = actions.onUpdateChannel
    val onToggleBlurUi = actions.onToggleBlurUi
    val onUpdateAppLock = actions.onUpdateAppLock
    val onCheckUpdates = actions.onCheckUpdates
    val onShowCurrentChangelog = actions.onShowCurrentChangelog
    val onOpenBatterySettings = actions.onOpenBatterySettings
    val onUpdateFlags = actions.onUpdateFlags

    val localCtx = LocalContext.current
    var showCustomDomainField by remember { mutableStateOf(false) }
    var customDomainInput by remember { mutableStateOf("") }
    var versionTapCount by remember { mutableIntStateOf(0) }
    var lastVersionTapMs by remember { mutableStateOf(0L) }
    var activeToast by remember { mutableStateOf<Toast?>(null) }

    var showDeveloperSheet by remember { mutableStateOf(false) }
    LaunchedEffect(showDeveloperSheet) {
        if (showDeveloperSheet) {
            showDeveloperSheet = false
            onOpenDeveloper()
        }
    }

    ReSection("Discord Rich Presence", Icons.Outlined.PlayArrow) {
        val rpcColor = when (discordRpcState) {
            DiscordRpcConnectionState.CONNECTED -> Color(0xFF23A55A)
            DiscordRpcConnectionState.CONNECTING -> LimeAccent
            DiscordRpcConnectionState.AUTH_ERROR, DiscordRpcConnectionState.ERROR -> DangerRed
            else -> TextMuted
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpenDiscordRpcSettings() }
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(rpcColor)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Discord RPC Settings & Preview",
                    color = TextPrimary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = discordRpcStatusText,
                    color = TextMuted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = "Open Discord RPC Settings",
                tint = TextMuted,
                modifier = Modifier.size(18.dp)
            )
        }
    }

    ReSection("App Lock & Privacy", Icons.Outlined.Lock) {
        val authLabel = when (settings.appLockAuthType) {
            SitePrefs.APPLOCK_AUTH_DIGITS -> if (settings.appLockBiometricEnabled) "Digits + Biometric" else "Digits PIN"
            SitePrefs.APPLOCK_AUTH_PASSWORD -> if (settings.appLockBiometricEnabled) "Password + Biometric" else "Password"
            else -> "Biometric / Device"
        }
        val recentsLabel = if (settings.appLockRecentsMode == SitePrefs.RECENTS_BLACK) " · Recents Hidden" else ""
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpenAppLock() }
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("App Lock & Privacy", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    text = if (settings.appLockEnabled) "$authLabel$recentsLabel" else "Off$recentsLabel",
                    color = TextMuted,
                    fontSize = 11.sp
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (settings.appLockEnabled) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(LimeAccent.copy(alpha = 0.16f))
                            .border(1.dp, LimeAccent.copy(alpha = 0.4f), RoundedCornerShape(5.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text("ON", color = LimeAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Icon(Icons.Outlined.ChevronRight, contentDescription = "Open App Lock", tint = TextMuted, modifier = Modifier.size(18.dp))
            }
        }
    }

    ReSection("Site Domain", Icons.Outlined.Public) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                settings.savedDomains.forEach { d ->
                    val active = d == settings.activeDomain
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (active) LimeAccent.copy(alpha = 0.14f) else ObsidianCard)
                            .border(
                                1.dp,
                                if (active) LimeAccent.copy(alpha = 0.55f) else ObsidianBorder,
                                RoundedCornerShape(7.dp)
                            )
                            .clickable { onSelectDomain(d) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(d, color = if (active) LimeAccent else TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        if (d !in SitePrefs.PRESET_DOMAINS) {
                            Icon(
                                Icons.Outlined.Close,
                                contentDescription = "Remove",
                                tint = TextMuted,
                                modifier = Modifier
                                    .size(13.dp)
                                    .clickable { onRemoveCustomDomain(d) }
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(ObsidianCard)
                        .border(1.dp, ObsidianBorder, RoundedCornerShape(7.dp))
                        .clickable { showCustomDomainField = !showCustomDomainField },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (showCustomDomainField) Icons.Outlined.Close else Icons.Outlined.Add,
                        contentDescription = "Add Domain",
                        tint = TextMuted,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
            AnimatedVisibility(visible = showCustomDomainField) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ReInput(
                        value = customDomainInput,
                        onValueChange = { customDomainInput = it },
                        placeholder = "Custom domain (e.g. reanime.to)",
                        modifier = Modifier.weight(1f)
                    )
                    ReButton(
                        text = "Use",
                        primary = true,
                        enabled = customDomainInput.isNotBlank(),
                        onClick = {
                            onSelectDomain(customDomainInput.trim())
                            customDomainInput = ""
                            showCustomDomainField = false
                        }
                    )
                }
            }
        }
    }

    ReSection("General", Icons.Outlined.Tune) {
        ReToggleRow(
            title = "Ad & Tracker Blocker",
            subtitle = "Blocks ad/popunder hosts natively",
            checked = settings.adBlockEnabled,
            onCheckedChange = { onUpdateFlags(it, null, null, null, null) }
        )
        ReDivider()
        ReToggleRow(
            title = "Blur UI",
            subtitle = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                "Live GPU blur behind sheets & dialogs (solid when off)"
            } else {
                "Requires Android 12+ (solid dark UI on this device)"
            },
            checked = settings.blurUiEnabled,
            onCheckedChange = { onToggleBlurUi(it) }
        )
        ReDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpenBatterySettings() }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("Battery Optimization", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Text("Allow unrestricted background execution", color = TextMuted, fontSize = 11.sp)
            }
            Icon(Icons.Outlined.OpenInNew, contentDescription = "Open", tint = TextMuted, modifier = Modifier.size(15.dp))
        }
    }

    ReSection("Updates", Icons.Outlined.Refresh) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = !isCheckingUpdate) { onCheckUpdates() }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = if (isCheckingUpdate) "Checking for updates..." else "Check for Updates",
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
                Text("Checks automatically on every app open", color = TextMuted, fontSize = 11.sp)
            }
            Text("Check", color = LimeAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        ReDivider()
        val isBetaChannel = settings.updateChannel == SitePrefs.UPDATE_CHANNEL_BETA
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                Text("Update Channel", color = TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                Text(
                    text = if (isBetaChannel) "Early beta builds (returns to Stable on next full release)" else "Tested stable releases",
                    color = TextMuted,
                    fontSize = 11.sp
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    SitePrefs.UPDATE_CHANNEL_STABLE to "Stable",
                    SitePrefs.UPDATE_CHANNEL_BETA to "Beta"
                ).forEach { (channelId, label) ->
                    val selected = settings.updateChannel == channelId
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) LimeAccent.copy(alpha = 0.16f) else ObsidianBg)
                            .border(
                                1.dp,
                                if (selected) LimeAccent.copy(alpha = 0.6f) else ObsidianBorder,
                                RoundedCornerShape(8.dp)
                            )
                            .clickable { if (!selected) onUpdateChannel(channelId) }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = label,
                            color = if (selected) LimeAccent else TextMuted,
                            fontSize = 11.5.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                        )
                    }
                }
            }
        }
        ReDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onShowCurrentChangelog() }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("Changelog", color = TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                Text("View v${BuildConfig.VERSION_NAME} what's new", color = TextMuted, fontSize = 11.sp)
            }
            Text("Open", color = LimeAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }

    // Public Diagnostics & Logs (plus hidden Developer Options once 7-tap unlocked)
    ReSection("Diagnostics", Icons.Outlined.OutlinedBuild) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showDeveloperSheet = true }
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Diagnostics & Logs", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    text = if (settings.devToolsEnabled) "Live logs (${debugEntries.size}) & Developer Options" else "Full debug mode & live logs (${debugEntries.size})",
                    color = TextMuted,
                    fontSize = 11.sp
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (settings.devToolsEnabled) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(LimeAccent.copy(alpha = 0.16f))
                            .border(1.dp, LimeAccent.copy(alpha = 0.4f), RoundedCornerShape(5.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "DEV",
                            color = LimeAccent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Icon(Icons.Outlined.ChevronRight, contentDescription = "Open Diagnostics", tint = TextMuted, modifier = Modifier.size(18.dp))
            }
        }
    }

    ReSection("About", Icons.Outlined.Info) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { openUrl("https://github.com/ObitoAbyss") }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AsyncRemoteImage(
                    url = "https://github.com/ObitoAbyss.png?size=128",
                    fallbackText = "OA",
                    shape = CircleShape,
                    modifier = Modifier.size(36.dp)
                )
                Column {
                    Text("ObitoAbyss", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text("Creator & Maintainer · github.com/ObitoAbyss", color = TextMuted, fontSize = 11.sp)
                }
            }
            Icon(Icons.Outlined.OpenInNew, contentDescription = "Open GitHub", tint = TextMuted, modifier = Modifier.size(15.dp))
        }
        ReDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    fun showQuickToast(msg: String) {
                        activeToast?.cancel()
                        activeToast = Toast.makeText(localCtx, msg, Toast.LENGTH_SHORT).also { it.show() }
                    }
                    if (settings.devToolsEnabled) {
                        showQuickToast("Developer Options already unlocked")
                    } else {
                        val now = System.currentTimeMillis()
                        versionTapCount = if (now - lastVersionTapMs <= 500L) versionTapCount + 1 else 1
                        lastVersionTapMs = now
                        val remaining = 7 - versionTapCount
                        when {
                            remaining <= 0 -> {
                                versionTapCount = 0
                                onUpdateFlags(null, null, null, true, null)
                                showQuickToast("Developer Options unlocked")
                            }
                            remaining in 1..3 -> {
                                showQuickToast("$remaining ${if (remaining == 1) "step" else "steps"} away from Developer Options")
                            }
                        }
                    }
                }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("App Version", color = TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                Text("Re:anime X v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})", color = TextMuted, fontSize = 11.sp)
            }
            Text("v${BuildConfig.VERSION_NAME}", color = TextMuted, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
        }
        ReDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ReButton("GitHub", false, modifier = Modifier.weight(1f)) { openUrl("https://github.com/ObitoAbyss/Re-Anime-X") }
            ReButton("Releases", false, modifier = Modifier.weight(1f)) { openUrl("https://github.com/ObitoAbyss/Re-Anime-X/releases") }
            ReButton("Issues", false, modifier = Modifier.weight(1f)) { openUrl("https://github.com/ObitoAbyss/Re-Anime-X/issues") }
        }
    }
}

@Composable
internal fun DeveloperSubPage(
    settings: AppSettings,
    debugEntries: List<DebugLogEntry>,
    onUpdateFlags: (Boolean?, Boolean?, Boolean?, Boolean?, Boolean?) -> Unit,
    onToggleFullDebugMode: (Boolean) -> Unit,
    onToggleForceLocalProxyDebug: (Boolean) -> Unit,
    onOpenDevToolsExporter: () -> Unit,
    onExportDebugLogFile: () -> Unit,
    onCopyDebugLogs: () -> Unit,
    onClearDebugLogs: () -> Unit,
    onRefreshDebugLogs: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val localCtx = LocalContext.current
    var logsExpanded by remember { mutableStateOf(true) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(ObsidianCard)
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(8.dp))
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = TextPrimary, modifier = Modifier.size(16.dp))
            }
            Column {
                Text("Diagnostics & Logs", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = if (settings.devToolsEnabled) "Live logs & unlocked Developer Options" else "Verbose debug mode & scrollable live logs",
                    color = TextMuted,
                    fontSize = 11.sp
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ReSection("Debug Logging", Icons.Outlined.OutlinedBuild) {
                ReToggleRow(
                    title = "Full Debug Mode",
                    subtitle = "Verbose logs (2,000 lines, ms timestamps, threads, redacted tokens)",
                    checked = settings.fullDebugModeEnabled,
                    onCheckedChange = onToggleFullDebugMode
                )
                ReDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ReButton("Share .txt", true, modifier = Modifier.weight(1f), onClick = onExportDebugLogFile)
                    ReButton("Copy", false, modifier = Modifier.weight(1f), onClick = onCopyDebugLogs)
                    ReButton("Clear", false, onClick = onClearDebugLogs)
                }
            }

            if (settings.devToolsEnabled) {
                ReSection("Developer Options", Icons.Outlined.OutlinedBuild) {
                    ReToggleRow(
                        title = "Floating Record / SNAP Pill",
                        subtitle = "Tap to start/stop recording timeline & export CSS/API/DOM",
                        checked = settings.floatingSnapshotEnabled,
                        onCheckedChange = { onUpdateFlags(null, null, null, null, it) }
                    )
                    ReDivider()
                    ReToggleRow(
                        title = "Force OkHttp Fallback (Debug)",
                        subtitle = "Route all Built-In HLS fetches through direct OkHttp fallback for testing",
                        checked = settings.forceLocalProxyDebug,
                        onCheckedChange = onToggleForceLocalProxyDebug
                    )
                    ReDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ReButton("DevTools", true, modifier = Modifier.weight(1f), onClick = onOpenDevToolsExporter)
                        ReButton("Hide Dev Options", false, modifier = Modifier.weight(1f)) {
                            onToggleForceLocalProxyDebug(false)
                            onUpdateFlags(null, null, null, false, false)
                            Toast.makeText(localCtx, "Developer Options hidden", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }

            run {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(ObsidianCard)
                        .border(1.dp, ObsidianBorder, RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { logsExpanded = !logsExpanded },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${if (logsExpanded) "▾" else "▸"} Live Logs (${debugEntries.size})",
                            color = TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Refresh",
                            color = CyanAccent,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { onRefreshDebugLogs() }
                        )
                    }
                    if (logsExpanded) {
                        val reversedLogs = remember(debugEntries) { debugEntries.reversed() }
                        if (reversedLogs.isEmpty()) {
                            Text("No log entries recorded yet.", color = TextMuted, fontSize = 11.sp)
                        } else {
                            // Independent scrollable LazyColumn so log sheet scrolls smoothly without fighting parent scroll
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 200.dp, max = 380.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(ObsidianBg)
                                    .border(1.dp, ObsidianBorder, RoundedCornerShape(8.dp))
                                    .padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                itemsIndexed(reversedLogs, key = { idx, e -> "${idx}_${e.tag}_${e.message.hashCode()}" }) { _, e ->
                                    Text(
                                        text = "[${e.tag}] ${e.message}",
                                        color = if (e.isError) DangerRed else TextMuted,
                                        fontSize = 10.5.sp,
                                        lineHeight = 14.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}


@Composable
internal fun AppLockSubPage(
    settings: AppSettings,
    onUpdateAppLock: (
        enabled: Boolean?,
        timeoutMin: Int?,
        hideRecents: Boolean?,
        pin: String?,
        recentsMode: String?,
        authType: String?,
        biometricEnabled: Boolean?
    ) -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }
    var secretInput by remember(settings.appLockPin, settings.appLockAuthType) {
        mutableStateOf(
            if (settings.appLockAuthType == SitePrefs.APPLOCK_AUTH_DIGITS) {
                settings.appLockPin.filter { it.isDigit() }
            } else {
                settings.appLockPin
            }
        )
    }
    var showSecret by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Outlined.ArrowBack, contentDescription = "Back", tint = TextPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("App Lock & Privacy", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text("Configure PIN, password, biometrics & recents protection", color = TextMuted, fontSize = 11.sp)
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ReSection("Lock Protection", Icons.Outlined.Lock) {
                ReToggleRow(
                    title = "Enable App Lock",
                    subtitle = "Require authentication when opening or returning to Re:anime X",
                    checked = settings.appLockEnabled,
                    onCheckedChange = { onUpdateAppLock(it, null, null, null, null, null, null) }
                )

                if (settings.appLockEnabled) {
                    ReDivider()
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Unlock Method", color = TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                SitePrefs.APPLOCK_AUTH_DIGITS to "Digits",
                                SitePrefs.APPLOCK_AUTH_PASSWORD to "Password",
                                SitePrefs.APPLOCK_AUTH_BIOMETRIC to "Biometric"
                            ).forEach { (mode, lbl) ->
                                val sel = settings.appLockAuthType == mode
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(if (sel) LimeAccent.copy(alpha = 0.16f) else ObsidianCard)
                                        .border(1.dp, if (sel) LimeAccent.copy(alpha = 0.55f) else ObsidianBorder, RoundedCornerShape(7.dp))
                                        .clickable {
                                            if (mode == SitePrefs.APPLOCK_AUTH_DIGITS) {
                                                secretInput = secretInput.filter { it.isDigit() }.take(8)
                                            }
                                            onUpdateAppLock(null, null, null, null, null, mode, null)
                                        }
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(lbl, color = if (sel) LimeAccent else TextPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }

                        if (settings.appLockAuthType != SitePrefs.APPLOCK_AUTH_BIOMETRIC) {
                            val isDigits = settings.appLockAuthType == SitePrefs.APPLOCK_AUTH_DIGITS
                            Text(
                                text = if (isDigits) "Digits PIN (4–8 digits, numeric keypad)" else "Password (alphabets / characters)",
                                color = TextMuted,
                                fontSize = 11.sp
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ReInput(
                                    value = secretInput,
                                    onValueChange = { v ->
                                        secretInput = if (isDigits) v.filter { it.isDigit() }.take(8) else v.take(32)
                                    },
                                    placeholder = if (isDigits) "Enter 4-8 digits" else "Enter password",
                                    keyboardType = if (isDigits) KeyboardType.NumberPassword else KeyboardType.Password,
                                    visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                                    modifier = Modifier.weight(1f)
                                )
                                ReButton(
                                    text = if (showSecret) "Hide" else "Show",
                                    primary = false,
                                    onClick = { showSecret = !showSecret }
                                )
                                ReButton(
                                    text = "Save",
                                    primary = true,
                                    enabled = if (isDigits) secretInput.length >= 4 else secretInput.isNotBlank(),
                                    onClick = {
                                        onUpdateAppLock(null, null, null, secretInput, null, settings.appLockAuthType, null)
                                    }
                                )
                            }
                            if (settings.appLockPin.isBlank()) {
                                Text(
                                    text = if (isDigits) "Save at least 4 digits to lock with a PIN." else "Save a password to lock with a password.",
                                    color = Color(0xFFFBBF24),
                                    fontSize = 10.5.sp
                                )
                            }
                        }
                    }

                    if (settings.appLockAuthType != SitePrefs.APPLOCK_AUTH_BIOMETRIC) {
                        ReDivider()
                        ReToggleRow(
                            title = "Allow Biometric Unlock",
                            subtitle = "Also show Fingerprint / Face ID prompt on the lock screen",
                            checked = settings.appLockBiometricEnabled,
                            onCheckedChange = { onUpdateAppLock(null, null, null, null, null, null, it) }
                        )
                    }

                    ReDivider()
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Auto-Lock Delay", color = TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(0 to "Immediately", 1 to "1 min", 5 to "5 min").forEach { (mins, lbl) ->
                                val sel = settings.appLockTimeoutMin == mins
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(if (sel) LimeAccent.copy(alpha = 0.16f) else ObsidianCard)
                                        .border(1.dp, if (sel) LimeAccent.copy(alpha = 0.55f) else ObsidianBorder, RoundedCornerShape(7.dp))
                                        .clickable { onUpdateAppLock(null, mins, null, null, null, null, null) }
                                        .padding(vertical = 7.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(lbl, color = if (sel) LimeAccent else TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }

            ReSection("Recents Privacy", Icons.Outlined.Lock) {
                val hideInRecents = settings.appLockRecentsMode == SitePrefs.RECENTS_BLACK
                ReToggleRow(
                    title = "Pitch-Black Recents Screen",
                    subtitle = if (hideInRecents)
                        "Hides app preview with a pitch-black screen in Android app switcher"
                    else
                        "Show normal preview in Android app switcher",
                    checked = hideInRecents,
                    onCheckedChange = { enabled ->
                        onUpdateAppLock(
                            null,
                            null,
                            null,
                            null,
                            if (enabled) SitePrefs.RECENTS_BLACK else SitePrefs.RECENTS_OFF,
                            null,
                            null
                        )
                    }
                )
            }

            Spacer(Modifier.height(14.dp))
        }
    }
}
