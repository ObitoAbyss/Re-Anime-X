package com.obitoabyss.reanimex.ui

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.material.icons.outlined.SwapVert
import com.obitoabyss.reanimex.R
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.obitoabyss.reanimex.data.DiscordRpcConfig
import com.obitoabyss.reanimex.ui.theme.DangerRed
import com.obitoabyss.reanimex.ui.theme.LimeAccent
import com.obitoabyss.reanimex.ui.theme.ObsidianBg
import com.obitoabyss.reanimex.ui.theme.ObsidianBorder
import com.obitoabyss.reanimex.ui.theme.ObsidianCard
import com.obitoabyss.reanimex.ui.theme.ObsidianInputBorder
import com.obitoabyss.reanimex.ui.theme.ObsidianSurface
import com.obitoabyss.reanimex.ui.theme.TextMuted
import com.obitoabyss.reanimex.ui.theme.TextPrimary
import com.obitoabyss.reanimex.web.DiscordRpcConnectionState
import com.obitoabyss.reanimex.web.DiscordRpcManager
import com.obitoabyss.reanimex.web.RpcAnimeSearchResult
import com.obitoabyss.reanimex.web.RpcPlaybackState
import com.obitoabyss.reanimex.web.RpcSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.WindowManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

private val DiscordCardBg = Color(0xFF111214)
private val DiscordInnerBg = Color(0xFF1E1F22)
private val DiscordBlurple = Color(0xFF5865F2)
private val DiscordGreen = Color(0xFF23A55A)
private val DiscordMuted = Color(0xFFB5BAC1)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DiscordRpcSettingsSheet(
    config: DiscordRpcConfig,
    connectionState: DiscordRpcConnectionState,
    statusDetail: String,
    activePlayback: RpcPlaybackState?,
    onUpdateConfig: (DiscordRpcConfig) -> Unit,
    onOpenDiscordLogin: () -> Unit,
    onDisconnect: () -> Unit,
    onSearchAnime: suspend (String) -> Result<List<RpcAnimeSearchResult>> = { Result.success(emptyList()) },
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val pagerState = rememberPagerState(initialPage = 1, pageCount = { 3 })
    val uiScope = rememberCoroutineScope()

    var showManualToken by remember { mutableStateOf(false) }
    var manualTokenInput by remember(config.token) { mutableStateOf(config.token) }
    var btn1LabelInput by remember(config.button1Label) { mutableStateOf(config.button1Label) }
    var btn1UrlInput by remember(config.button1Url) { mutableStateOf(config.button1Url) }
    var btn2LabelInput by remember(config.button2Label) { mutableStateOf(config.button2Label) }
    var btn2UrlInput by remember(config.button2Url) { mutableStateOf(config.button2Url) }
    var listEntryInput by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<RpcAnimeSearchResult>>(emptyList()) }
    var isSearchingAnime by remember { mutableStateOf(false) }
    var searchErrorText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(listEntryInput) {
        val q = listEntryInput.trim()
        if (q.length < 2) {
            searchResults = emptyList()
            isSearchingAnime = false
            searchErrorText = null
            return@LaunchedEffect
        }
        isSearchingAnime = true
        searchErrorText = null
        delay(300L)
        onSearchAnime(q)
            .onSuccess { list ->
                searchResults = list
                searchErrorText = null
            }
            .onFailure {
                searchResults = emptyList()
                searchErrorText = "Search unavailable — tap Add to enter manually"
            }
        isSearchingAnime = false
    }


    val samplePlayback = remember(activePlayback) {
        if (activePlayback != null && activePlayback.source != RpcSource.BROWSING) {
            activePlayback
        } else {
            RpcPlaybackState(
                source = RpcSource.ONLINE_WEBVIEW,
                title = "Frieren: Beyond Journey's End",
                slug = "frieren-beyond-journeys-end",
                episode = "12",
                lang = "sub",
                posterUrl = "",
                watchUrl = "https://reanime.to",
                isPlaying = true,
                positionSec = 524.0,
                durationSec = 1440.0
            )
        }
    }
    val preview = remember(config, samplePlayback) {
        DiscordRpcManager.buildPreview(config, samplePlayback)
    }

    val statusColor = when (connectionState) {
        DiscordRpcConnectionState.CONNECTED -> DiscordGreen
        DiscordRpcConnectionState.CONNECTING -> LimeAccent
        DiscordRpcConnectionState.AUTH_ERROR, DiscordRpcConnectionState.ERROR -> DangerRed
        else -> TextMuted
    }
    val statusBadgeText = when (connectionState) {
        DiscordRpcConnectionState.CONNECTED -> "Connected"
        DiscordRpcConnectionState.CONNECTING -> "Connecting"
        DiscordRpcConnectionState.AUTH_ERROR -> "Auth Error"
        DiscordRpcConnectionState.ERROR -> "Error"
        DiscordRpcConnectionState.DISCONNECTED -> "Disconnected"
        DiscordRpcConnectionState.OFF -> "Off"
    }

    val blurUiActive = LocalBlurUiEnabled.current
    val useLiveWindowBlur = blurUiActive && rememberLiveWindowBlurAvailable()
    val sheetRootBg = when {
        useLiveWindowBlur -> Color.Transparent
        blurUiActive -> Color(0x9606080C)
        else -> Color(0xF2000000)
    }
    val sheetBackdrop = LocalSheetBackdropBitmap.current
    val density = LocalDensity.current

    val rpcContent: @Composable () -> Unit = {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(sheetRootBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        // 1. Clean Top Header Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Outlined.ArrowBack, contentDescription = "Back", tint = TextPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Discord Rich Presence",
                    color = TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = statusDetail,
                    color = TextMuted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(statusColor.copy(alpha = 0.14f))
                    .border(1.dp, statusColor.copy(alpha = 0.4f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(statusColor)
                )
                Text(
                    text = statusBadgeText,
                    color = statusColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // 2. PINNED LIVE DISCORD CARD PREVIEW (Always visible while editing!)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (LocalBlurUiEnabled.current) Color(0x5A0A0C12) else Color(0xF2000000))
                    .border(1.dp, Color(0xFF2B2D31), RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${preview.headerLabel} ${preview.topName.uppercase()}",
                        color = DiscordMuted,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    val isLive = connectionState == DiscordRpcConnectionState.CONNECTED && activePlayback != null
                    Text(
                        text = if (isLive) "LIVE" else "PREVIEW",
                        color = if (isLive) DiscordGreen else LimeAccent,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background((if (isLive) DiscordGreen else LimeAccent).copy(alpha = 0.14f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }

                if (preview.hiddenReason != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (LocalBlurUiEnabled.current) Color(0x6612151C) else Color(0xF20A0A0A))
                            .padding(10.dp)
                    ) {
                        Text(preview.hiddenReason, color = DiscordMuted, fontSize = 11.5.sp)
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(11.dp)
                    ) {
                        if (config.showPosterArt) {
                            Box(modifier = Modifier.size(60.dp)) {
                                AsyncRemoteImage(
                                    url = preview.posterUrl,
                                    fallbackText = preview.topName,
                                    modifier = Modifier.fillMaxSize(),
                                    shape = RoundedCornerShape(10.dp)
                                )
                                if (config.showSmallAppBadge) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(if (LocalBlurUiEnabled.current) Color(0x5A0A0C12) else Color(0xF2000000))
                                            .padding(2.dp)
                                    ) {
                                        Image(
                                            painter = painterResource(id = R.drawable.ic_launcher_foreground),
                                            contentDescription = "Re:anime X",
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .clip(CircleShape)
                                                .background(Color.Black)
                                        )
                                    }
                                }
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = preview.details.ifBlank { preview.topName },
                                color = Color.White,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (preview.state.isNotBlank()) {
                                Text(
                                    text = preview.state,
                                    color = DiscordMuted,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (preview.showTimestamps) {
                                Spacer(Modifier.height(3.dp))
                                LinearProgressIndicator(
                                    progress = { preview.progressFraction },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(3.5.dp)
                                        .clip(RoundedCornerShape(2.dp)),
                                    color = Color.White,
                                    trackColor = Color(0xFF3F4147)
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(preview.elapsedLabel, color = DiscordMuted, fontSize = 9.5.sp)
                                    Text(preview.totalLabel, color = DiscordMuted, fontSize = 9.5.sp)
                                }
                            }
                        }
                    }

                    if (preview.buttons.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            preview.buttons.forEach { (lbl, _) ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color(0xFF3A3C42))
                                        .padding(vertical = 6.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = lbl,
                                        color = Color.White,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3. 3-Tab Global Draggable Pill Bar (Account · Customize · Privacy)
            val rpcTabs = listOf(
                Pair("Account", Icons.Outlined.Person),
                Pair("Customize", Icons.Outlined.Tune),
                Pair("Privacy", Icons.Outlined.Lock)
            )
            ReAnimeIconPillBar(
                items = rpcTabs,
                selectedIndex = pagerState.currentPage,
                livePageFraction = pagerState.currentPage + pagerState.currentPageOffsetFraction,
                onSelectIndex = { idx -> uiScope.launch { pagerState.animateScrollToPage(idx) } },
                height = 36.dp
            )
        }

        // 4. Swipeable 3-Tab Content (HorizontalPager)
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) { page ->
            val pageScrollState = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(pageScrollState)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (page) {
                    // TAB 0: ACCOUNT & ADVANCED
                    0 -> {
                        RpcSectionCard("Discord Account", Icons.Outlined.Person) {
                            RpcToggleRow(
                                title = "Enable Discord RPC",
                                subtitle = "Share your live anime status on Discord",
                                checked = config.enabled,
                                onCheckedChange = { onUpdateConfig(config.copy(enabled = it)) }
                            )
                            ReDivider()
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ReButton(
                                    text = if (config.token.isBlank()) "Connect Discord" else "Re-Login Discord",
                                    primary = false,
                                    accentBg = if (config.token.isBlank()) DiscordBlurple else null,
                                    modifier = Modifier.weight(1f),
                                    onClick = onOpenDiscordLogin
                                )
                                if (config.token.isNotBlank()) {
                                    ReButton(
                                        text = "Disconnect",
                                        primary = false, destructive = true,
                                        onClick = onDisconnect
                                    )
                                }
                            }
                            Text(
                                text = if (showManualToken) "Hide manual token input" else "Or paste Discord token manually",
                                color = LimeAccent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clickable { showManualToken = !showManualToken }
                                    .padding(vertical = 2.dp)
                            )
                            if (showManualToken) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    ReInput(
                                        value = manualTokenInput,
                                        onValueChange = { manualTokenInput = it },
                                        placeholder = "Paste Discord user token...",
                                        modifier = Modifier.weight(1f)
                                    )
                                    ReButton(
                                        text = "Save",
                                        primary = true,
                                        onClick = {
                                            val cleaned = manualTokenInput.trim().trim('"')
                                            onUpdateConfig(config.copy(token = cleaned, enabled = cleaned.isNotBlank()))
                                        }
                                    )
                                }
                            }
                        }


                    }

                    // TAB 1: CUSTOMIZE (Appearance & Buttons)
                    1 -> {
                        RpcSectionCard("Appearance & Activity", Icons.Outlined.Tune) {
                            Text("Activity Type", color = TextMuted, fontSize = 11.sp)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ReSegmentPill(
                                    text = "Watching",
                                    selected = config.activityType == 3,
                                    modifier = Modifier.weight(1f),
                                    onClick = { onUpdateConfig(config.copy(activityType = 3)) }
                                )
                                ReSegmentPill(
                                    text = "Playing",
                                    selected = config.activityType == 0,
                                    modifier = Modifier.weight(1f),
                                    onClick = { onUpdateConfig(config.copy(activityType = 0)) }
                                )
                            }

                            Spacer(Modifier.height(2.dp))
                            Text("Title Placement", color = TextMuted, fontSize = 11.sp)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ReSegmentPill(
                                    text = "App on Top",
                                    selected = config.titlePlacement == DiscordRpcConfig.TITLE_APP_TOP,
                                    modifier = Modifier.weight(1f),
                                    onClick = { onUpdateConfig(config.copy(titlePlacement = DiscordRpcConfig.TITLE_APP_TOP)) }
                                )
                                ReSegmentPill(
                                    text = "Anime on Top",
                                    selected = config.titlePlacement == DiscordRpcConfig.TITLE_ANIME_TOP,
                                    modifier = Modifier.weight(1f),
                                    onClick = { onUpdateConfig(config.copy(titlePlacement = DiscordRpcConfig.TITLE_ANIME_TOP)) }
                                )
                            }

                            ReDivider()
                            RpcToggleRow(
                                title = "Anime Poster Artwork",
                                subtitle = "Proxy anime cover art to Discord card",
                                checked = config.showPosterArt,
                                onCheckedChange = { onUpdateConfig(config.copy(showPosterArt = it)) }
                            )
                            RpcToggleRow(
                                title = "Cover Art App Badge",
                                subtitle = "Show Re:anime X icon in the cover art corner with repo tooltip",
                                checked = config.showSmallAppBadge,
                                onCheckedChange = { onUpdateConfig(config.copy(showSmallAppBadge = it)) }
                            )
                            ReDivider()
                            RpcToggleRow(
                                title = "Live Progress Bar",
                                subtitle = "Sync elapsed & remaining episode time",
                                checked = config.showTimestamps,
                                onCheckedChange = { onUpdateConfig(config.copy(showTimestamps = it)) }
                            )
                            ReDivider()
                            RpcToggleRow(
                                title = "Show Paused State",
                                subtitle = "Append (Paused) when playback pauses",
                                checked = config.showPausedState,
                                onCheckedChange = { onUpdateConfig(config.copy(showPausedState = it)) }
                            )
                            ReDivider()
                            RpcToggleRow(
                                title = "Show Browsing Status",
                                subtitle = "Show 'Browsing Re:anime X' on Home/Search",
                                checked = config.showBrowsingState,
                                onCheckedChange = { onUpdateConfig(config.copy(showBrowsingState = it)) }
                            )
                        }

                        RpcSectionCard("Custom Buttons (Max 2)", Icons.Outlined.Tune) {
                            RpcToggleRow(
                                title = "Show Custom Buttons",
                                subtitle = "Visible to friends viewing your profile (Discord hides your own buttons locally).",
                                checked = config.buttonsEnabled,
                                onCheckedChange = { onUpdateConfig(config.copy(buttonsEnabled = it)) }
                            )
                            if (config.buttonsEnabled) {
                                ReDivider()
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (LocalBlurUiEnabled.current) Color(0x52080A10) else Color(0xF2000000))
                                        .border(1.dp, ObsidianBorder, RoundedCornerShape(10.dp))
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    RpcToggleRow(
                                        title = "Button 1",
                                        subtitle = "Default: Get Re:anime X repo link",
                                        checked = config.button1Enabled,
                                        onCheckedChange = { onUpdateConfig(config.copy(button1Enabled = it)) }
                                    )
                                    if (config.button1Enabled) {
                                        ReInput(
                                            value = btn1LabelInput,
                                            onValueChange = { btn1LabelInput = it },
                                            placeholder = "Get Re:anime X", modifier = Modifier.fillMaxWidth())
                                        ReInput(
                                            value = btn1UrlInput,
                                            onValueChange = { btn1UrlInput = it },
                                            placeholder = "https://github.com/ObitoAbyss/Re-Anime-X", modifier = Modifier.fillMaxWidth())
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(if (LocalBlurUiEnabled.current) Color(0x52080A10) else Color(0xF2000000))
                                            .border(1.dp, ObsidianBorder, RoundedCornerShape(999.dp))
                                            .clickable {
                                                val tmpL = btn1LabelInput
                                                val tmpU = btn1UrlInput
                                                btn1LabelInput = btn2LabelInput
                                                btn1UrlInput = btn2UrlInput
                                                btn2LabelInput = tmpL
                                                btn2UrlInput = tmpU
                                                onUpdateConfig(
                                                    config.copy(
                                                        button1Enabled = config.button2Enabled,
                                                        button1Label = btn1LabelInput.trim(),
                                                        button1Url = btn1UrlInput.trim(),
                                                        button2Enabled = config.button1Enabled,
                                                        button2Label = btn2LabelInput.trim(),
                                                        button2Url = btn2UrlInput.trim()
                                                    )
                                                )
                                            }
                                            .padding(horizontal = 12.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(Icons.Outlined.SwapVert, contentDescription = "Swap button order", tint = LimeAccent, modifier = Modifier.size(14.dp))
                                        Text("Swap Order", color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }

                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (LocalBlurUiEnabled.current) Color(0x52080A10) else Color(0xF2000000))
                                        .border(1.dp, ObsidianBorder, RoundedCornerShape(10.dp))
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    RpcToggleRow(
                                        title = "Button 2",
                                        subtitle = "Leave URL blank to auto-link current watch page",
                                        checked = config.button2Enabled,
                                        onCheckedChange = { onUpdateConfig(config.copy(button2Enabled = it)) }
                                    )
                                    if (config.button2Enabled) {
                                        ReInput(
                                            value = btn2LabelInput,
                                            onValueChange = { btn2LabelInput = it },
                                            placeholder = "Watch Episode", modifier = Modifier.fillMaxWidth())
                                        ReInput(
                                            value = btn2UrlInput,
                                            onValueChange = { btn2UrlInput = it },
                                            placeholder = "https://... (blank = current watch URL)",
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }

                                ReButton(
                                    text = "Apply Buttons",
                                    primary = false,
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = {
                                        onUpdateConfig(
                                            config.copy(
                                                button1Label = btn1LabelInput.trim().ifBlank { "Get Re:anime X" },
                                                button1Url = btn1UrlInput.trim().ifBlank { "https://github.com/ObitoAbyss/Re-Anime-X" },
                                                button2Label = btn2LabelInput.trim().ifBlank { "Watch Episode" },
                                                button2Url = btn2UrlInput.trim()
                                            )
                                        )
                                    }
                                )
                            }
                        }
                    }

                    // TAB 2: PRIVACY, NSFW & PER-TITLE LIST
                    else -> {
                        if (activePlayback != null && activePlayback.source != RpcSource.BROWSING && activePlayback.title.isNotBlank()) {
                            val isAllowMode = config.listMode == DiscordRpcConfig.LIST_MODE_ALLOWLIST
                            val targetList = if (isAllowMode) config.allowedTitles else config.excludedTitles
                            val alreadyInList = targetList.any { DiscordRpcManager.matchesListEntry(activePlayback, it) }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (LocalBlurUiEnabled.current) Color(0x52080A10) else Color(0xF2000000))
                                    .border(1.dp, ObsidianBorder, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Now Watching", color = TextMuted, fontSize = 10.sp)
                                    Text(
                                        text = activePlayback.title,
                                        color = TextPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                ReButton(
                                    text = when {
                                        isAllowMode && alreadyInList -> "Remove"
                                        isAllowMode -> "Allow"
                                        alreadyInList -> "Un-exclude"
                                        else -> "Exclude"
                                    },
                                    primary = !alreadyInList,
                                    onClick = {
                                        val updated = if (alreadyInList) {
                                            targetList.filterNot { DiscordRpcManager.matchesListEntry(activePlayback, it) }
                                        } else {
                                            targetList + DiscordRpcManager.formatListEntry(activePlayback.title, activePlayback.slug)
                                        }
                                        onUpdateConfig(
                                            if (isAllowMode) config.copy(allowedTitles = updated)
                                            else config.copy(excludedTitles = updated)
                                        )
                                    }
                                )
                            }
                        }

                        RpcSectionCard("NSFW & Per-Title Filter", Icons.Outlined.Lock) {
                            RpcToggleRow(
                                title = "Hide NSFW / 18+ Titles",
                                subtitle = "Auto-detect 18+, R+, Rx, Ecchi & Hentai tags",
                                checked = config.hideNsfw,
                                onCheckedChange = { onUpdateConfig(config.copy(hideNsfw = it)) }
                            )
                            if (config.hideNsfw) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    ReSegmentPill(
                                        text = "Hide RPC",
                                        selected = config.nsfwAction == DiscordRpcConfig.NSFW_ACTION_HIDE,
                                        modifier = Modifier.weight(1f),
                                        onClick = { onUpdateConfig(config.copy(nsfwAction = DiscordRpcConfig.NSFW_ACTION_HIDE)) }
                                    )
                                    ReSegmentPill(
                                        text = "Mask Title",
                                        selected = config.nsfwAction == DiscordRpcConfig.NSFW_ACTION_MASK,
                                        modifier = Modifier.weight(1f),
                                        onClick = { onUpdateConfig(config.copy(nsfwAction = DiscordRpcConfig.NSFW_ACTION_MASK)) }
                                    )
                                }
                            }

                            ReDivider()
                            Text("Per-Title Filter Mode", color = TextMuted, fontSize = 11.sp)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ReSegmentPill(
                                    text = "Exclude List",
                                    selected = config.listMode == DiscordRpcConfig.LIST_MODE_BLOCKLIST,
                                    modifier = Modifier.weight(1f),
                                    onClick = { onUpdateConfig(config.copy(listMode = DiscordRpcConfig.LIST_MODE_BLOCKLIST)) }
                                )
                                ReSegmentPill(
                                    text = "Allow List Only",
                                    selected = config.listMode == DiscordRpcConfig.LIST_MODE_ALLOWLIST,
                                    modifier = Modifier.weight(1f),
                                    onClick = { onUpdateConfig(config.copy(listMode = DiscordRpcConfig.LIST_MODE_ALLOWLIST)) }
                                )
                            }

                            val isAllowMode = config.listMode == DiscordRpcConfig.LIST_MODE_ALLOWLIST
                            val activeList = if (isAllowMode) config.allowedTitles else config.excludedTitles
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ReInput(
                                    value = listEntryInput,
                                    onValueChange = { listEntryInput = it },
                                    placeholder = if (isAllowMode) "Search Re:ANIME to allow..." else "Search Re:ANIME to exclude...",
                                    modifier = Modifier.weight(1f)
                                )
                                ReButton(
                                    text = "Add",
                                    primary = true,
                                    onClick = {
                                        val entry = listEntryInput.trim()
                                        if (entry.isNotBlank() && activeList.none {
                                                DiscordRpcManager.displayTitleForEntry(it).equals(entry, ignoreCase = true) ||
                                                    it.equals(entry, ignoreCase = true)
                                            }
                                        ) {
                                            val next = activeList + entry
                                            onUpdateConfig(
                                                if (isAllowMode) config.copy(allowedTitles = next)
                                                else config.copy(excludedTitles = next)
                                            )
                                            listEntryInput = ""
                                        }
                                    }
                                )
                            }

                            if (listEntryInput.trim().length >= 2) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (LocalBlurUiEnabled.current) Color(0x66080A10) else ObsidianSurface)
                                        .border(1.dp, ObsidianBorder, RoundedCornerShape(10.dp))
                                        .padding(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    when {
                                        isSearchingAnime -> {
                                            LinearProgressIndicator(
                                                modifier = Modifier.fillMaxWidth().height(2.dp),
                                                color = LimeAccent,
                                                trackColor = ObsidianBorder
                                            )
                                            Text(
                                                text = "Searching Re:ANIME...",
                                                color = TextMuted,
                                                fontSize = 10.5.sp
                                            )
                                        }
                                        searchErrorText != null -> {
                                            Text(
                                                text = searchErrorText.orEmpty(),
                                                color = TextMuted,
                                                fontSize = 10.5.sp
                                            )
                                        }
                                        searchResults.isEmpty() -> {
                                            Text(
                                                text = "No matching anime found — tap Add to enter manually.",
                                                color = TextMuted,
                                                fontSize = 10.5.sp
                                            )
                                        }
                                        else -> {
                                            searchResults.forEachIndexed { idx, anime ->
                                                val alreadyAdded = DiscordRpcManager.listContainsAnime(
                                                    activeList,
                                                    anime.animeId,
                                                    anime.title
                                                )
                                                val metaParts = buildList {
                                                    if (anime.format.isNotBlank()) add(anime.format)
                                                    if (anime.seasonYear > 0) add(anime.seasonYear.toString())
                                                    if (anime.episodes > 0) add("${anime.episodes} ep")
                                                }
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .clickable {
                                                            val next = if (alreadyAdded) {
                                                                activeList.filterNot { existing ->
                                                                    val eSlug = DiscordRpcManager.slugForEntry(existing)
                                                                    val eTitle = DiscordRpcManager.displayTitleForEntry(existing)
                                                                    (eSlug.isNotBlank() && eSlug.equals(anime.animeId, ignoreCase = true)) ||
                                                                        DiscordRpcManager.normalizeSlugKey(eTitle) == DiscordRpcManager.normalizeSlugKey(anime.title)
                                                                }
                                                            } else {
                                                                activeList + DiscordRpcManager.formatListEntry(anime.title, anime.animeId)
                                                            }
                                                            onUpdateConfig(
                                                                if (isAllowMode) config.copy(allowedTitles = next)
                                                                else config.copy(excludedTitles = next)
                                                            )
                                                        }
                                                        .padding(vertical = 4.dp, horizontal = 4.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    AsyncRemoteImage(
                                                        url = anime.posterUrl,
                                                        fallbackText = anime.title,
                                                        shape = RoundedCornerShape(6.dp),
                                                        modifier = Modifier.size(width = 32.dp, height = 46.dp)
                                                    )
                                                    Column(
                                                        modifier = Modifier.weight(1f),
                                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                                    ) {
                                                        Text(
                                                            text = anime.title,
                                                            color = TextPrimary,
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        if (metaParts.isNotEmpty()) {
                                                            Text(
                                                                text = metaParts.joinToString(" • "),
                                                                color = TextMuted,
                                                                fontSize = 10.sp,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                        }
                                                    }
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(999.dp))
                                                            .background(if (alreadyAdded) Color(0x229BF63D) else LimeAccent)
                                                            .border(
                                                                1.dp,
                                                                if (alreadyAdded) LimeAccent.copy(alpha = 0.55f) else LimeAccent,
                                                                RoundedCornerShape(999.dp)
                                                            )
                                                            .padding(horizontal = 10.dp, vertical = 4.dp)
                                                    ) {
                                                        Text(
                                                            text = if (alreadyAdded) "Added" else "Add",
                                                            color = if (alreadyAdded) LimeAccent else Color(0xFF0A0C10),
                                                            fontSize = 10.5.sp,
                                                            fontWeight = FontWeight.Bold
                                                        )
                                                    }
                                                }
                                                if (idx < searchResults.lastIndex) {
                                                    HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.5f), thickness = 0.5.dp)
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            if (activeList.isEmpty()) {
                                Text(
                                    text = if (isAllowMode) "No allowed titles yet — RPC is paused until you add a title." else "No excluded anime titles.",
                                    color = TextMuted,
                                    fontSize = 10.5.sp
                                )
                            } else {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    activeList.forEach { item ->
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(if (LocalBlurUiEnabled.current) Color(0x52080A10) else Color(0xF2000000))
                                                .border(1.dp, ObsidianBorder, RoundedCornerShape(999.dp))
                                                .padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp)
                                        ) {
                                            Text(
                                                text = DiscordRpcManager.displayTitleForEntry(item),
                                                color = TextPrimary,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Icon(
                                                imageVector = Icons.Outlined.Close,
                                                contentDescription = "Remove",
                                                tint = TextMuted,
                                                modifier = Modifier
                                                    .size(14.dp)
                                                    .clickable {
                                                        val next = activeList.filterNot { it == item }
                                                        onUpdateConfig(
                                                            if (isAllowMode) config.copy(allowedTitles = next)
                                                            else config.copy(excludedTitles = next)
                                                        )
                                                    }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
        }
    }
    }

    if (useLiveWindowBlur) {
        val blurPx = with(density) { 26.dp.toPx() }.toInt().coerceIn(36, 76)
        TranslucentBlurDialog(
            onDismissRequest = onBack,
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            configureWindow = { win ->
                win.setFormat(PixelFormat.TRANSLUCENT)
                win.setBackgroundDrawable(ColorDrawable(0x7206080C))
                win.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
                win.setLayout(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    runCatching { win.setBackgroundBlurRadius(blurPx) }
                }
            }
        ) {
            rpcContent()
        }
    } else {
        BoxWithConstraints(modifier = Modifier.fillMaxSize().blockUnderlyingTouchAndScroll()) {
            val winW = with(density) { maxWidth.toPx() }
            val winH = with(density) { maxHeight.toPx() }
            if (blurUiActive && sheetBackdrop != null) {
                SheetBlurredBackdrop(
                    backdrop = sheetBackdrop,
                    windowWidthPx = winW,
                    windowHeightPx = winH
                )
            }
            rpcContent()
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun DiscordLoginWebViewDialog(
    onTokenCaptured: (String) -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler { onDismiss() }
    var captured by remember { mutableStateOf(false) }
    var loadProgress by remember { mutableStateOf(0) }
    var statusNote by remember { mutableStateOf("Loading Discord login...") }
    var webViewHolder by remember { mutableStateOf<WebView?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                webViewHolder?.stopLoading()
                webViewHolder?.loadUrl("about:blank")
                webViewHolder?.destroy()
            }
            webViewHolder = null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(if (LocalBlurUiEnabled.current) Color(0xA606080C) else Color(0xF2000000))
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(if (LocalBlurUiEnabled.current) Color(0x52080A10) else Color(0xF2000000))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Outlined.Close, contentDescription = "Close", tint = TextPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Connect Discord", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text(statusNote, color = TextMuted, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        ReDivider()
        if (loadProgress in 1..99) {
            LinearProgressIndicator(
                progress = { loadProgress / 100f },
                modifier = Modifier.fillMaxWidth().height(2.5.dp),
                color = DiscordBlurple,
                trackColor = ObsidianSurface
            )
        }

        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    setBackgroundColor(0xFF111214.toInt())
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.databaseEnabled = true
                    settings.javaScriptCanOpenWindowsAutomatically = true
                    settings.loadWithOverviewMode = true
                    settings.useWideViewPort = true
                    settings.userAgentString = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"
                    runCatching {
                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        cm.setAcceptThirdPartyCookies(this, true)
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            loadProgress = newProgress
                            if (newProgress >= 95 && !captured) {
                                statusNote = "Sign in to Discord to connect Rich Presence"
                            }
                        }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val scheme = request?.url?.scheme?.lowercase().orEmpty()
                            if (scheme == "discord" || scheme == "intent" || scheme == "market") return true
                            return false
                        }

                        override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                            if (request?.isForMainFrame == true) {
                                statusNote = "Load error: ${error?.description ?: "Network error"}"
                            }
                        }

                        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                            if (!captured && request != null) {
                                val u = request.url?.toString().orEmpty()
                                if (u.contains("discord.com/api/")) {
                                    val auth = request.requestHeaders?.entries
                                        ?.firstOrNull { it.key.equals("authorization", ignoreCase = true) }
                                        ?.value?.trim()?.trim('"').orEmpty()
                                    if (auth.length > 24 && !auth.startsWith("Bearer ", ignoreCase = true) && !auth.startsWith("Bot ", ignoreCase = true)) {
                                        captured = true
                                        post {
                                            statusNote = "Connected!"
                                            onTokenCaptured(auth)
                                        }
                                    }
                                }
                            }
                            return super.shouldInterceptRequest(view, request)
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            val u = url.orEmpty()
                            if (!captured && (u.contains("/channels") || u.contains("/app"))) {
                                val js = """
                                    (function(){
                                      try {
                                        var f = document.createElement('iframe');
                                        document.body.appendChild(f);
                                        var t = f.contentWindow && f.contentWindow.localStorage ? f.contentWindow.localStorage.getItem('token') : null;
                                        f.remove();
                                        return t ? String(t).replace(/^"|"$/g, '') : '';
                                      } catch(e) { return ''; }
                                    })();
                                """.trimIndent()
                                view?.evaluateJavascript(js) { raw ->
                                    val clean = raw.orEmpty().trim().trim('"').replace("\\\"", "")
                                    if (!captured && clean.length > 24 && clean != "null") {
                                        captured = true
                                        statusNote = "Connected!"
                                        onTokenCaptured(clean)
                                    }
                                }
                            }
                        }
                    }
                    loadUrl("https://discord.com/login")
                    webViewHolder = this
                }
            }
        )
    }
}

@Composable
private fun RpcSectionCard(
    title: String,
    icon: ImageVector? = null,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(start = 2.dp)
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = LimeAccent, modifier = Modifier.size(14.dp))
            }
            Text(title, color = TextMuted, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(if (LocalBlurUiEnabled.current) Color(0x52080A10) else Color(0xF2000000))
                .border(1.dp, ObsidianBorder, RoundedCornerShape(12.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            content()
        }
    }
}

@Composable
private fun RpcToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = TextMuted, fontSize = 10.5.sp)
        }
        ReSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
