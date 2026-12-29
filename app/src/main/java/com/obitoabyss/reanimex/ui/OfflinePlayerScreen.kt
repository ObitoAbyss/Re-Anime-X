package com.obitoabyss.reanimex.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material3.Icon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obitoabyss.reanimex.ui.theme.LimeAccent
import com.obitoabyss.reanimex.ui.theme.TextMuted
import com.obitoabyss.reanimex.ui.theme.TextPrimary
import com.obitoabyss.reanimex.web.EpisodeDownloadMeta
import com.obitoabyss.reanimex.web.OfflineAnimeMeta
import com.obitoabyss.reanimex.web.OfflineCommentItem
import com.obitoabyss.reanimex.web.OfflineEpisodeDetails
import com.obitoabyss.reanimex.web.OfflineEpisodeItem
import com.obitoabyss.reanimex.web.OfflinePlaybackMedia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

private val ArtThemeCyan = Color(0xFF23ADE5)
private val ArtChapterYellow = Color(0xFFFACC15)
private val ReAnimeBg = Color(0xFF000000)
private val ReAnimeCard = Color(0xFF0A0A0A)
private val ReAnimeSurface = Color(0xFF141414)
private val ReAnimeBorder = Color(0x1AFFFFFF)
private val ReAnimeDimText = Color(0xFF71717A)

internal data class OfflineControlItem(
    val id: String,
    val label: String,
    val enabled: Boolean,
    val place: String // "topbar" or "menu"
)

private fun defaultOfflineControls(): List<OfflineControlItem> = listOf(
    OfflineControlItem("screenLock", "Screen Lock", true, "topbar"),
    OfflineControlItem("silentTapPause", "Silent Tap Pause", false, "topbar"),
    OfflineControlItem("hold2x", "Hold-Slide Speed", true, "topbar"),
    OfflineControlItem("doubleTapSeek", "Double-Tap Seek", true, "topbar"),
    OfflineControlItem("swipeGestures", "Swipe Gestures", true, "menu"),
    OfflineControlItem("autoPip", "Auto PiP", false, "menu")
)

internal fun parseOfflineControls(jsonStr: String): List<OfflineControlItem> {
    val defs = defaultOfflineControls()
    if (jsonStr.isBlank()) return defs
    return runCatching {
        val arr = JSONArray(jsonStr)
        val out = mutableListOf<OfflineControlItem>()
        val seen = mutableSetOf<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            val def = defs.find { it.id == id } ?: continue
            val place = if (o.optString("place") == "menu") "menu" else "topbar"
            val en = if (id == "screenLock") true else o.optBoolean("enabled", def.enabled)
            out.add(def.copy(enabled = en, place = place))
            seen.add(id)
        }
        defs.forEach { if (!seen.contains(it.id)) out.add(it) }
        out
    }.getOrDefault(defs)
}

internal fun serializeOfflineControls(items: List<OfflineControlItem>): String {
    val arr = JSONArray()
    items.forEach { item ->
        arr.put(JSONObject().apply {
            put("id", item.id)
            put("enabled", item.enabled)
            put("place", item.place)
        })
    }
    return arr.toString()
}

private val localBitmapCache = object : android.util.LruCache<String, ImageBitmap>(16 * 1024) {
    override fun sizeOf(key: String, value: ImageBitmap): Int =
        ((value.width.toLong() * value.height.toLong() * 4L) / 1024L).coerceAtLeast(1L).toInt()
}

@Composable
private fun rememberLocalBitmap(file: File?, maxDimPx: Int = 512): ImageBitmap? {
    val key = remember(file?.absolutePath, maxDimPx) {
        if (file == null) null else "${file.absolutePath}@$maxDimPx"
    }
    val cached = key?.let { localBitmapCache.get(it) }
    val bmp by produceState<ImageBitmap?>(initialValue = cached, key1 = key) {
        if (cached != null) {
            value = cached
            return@produceState
        }
        value = if (file != null && key != null) {
            withContext(Dispatchers.IO) {
                if (!file.exists() || file.length() <= 0L) return@withContext null
                runCatching {
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(file.absolutePath, opts)
                    if (opts.outWidth <= 0 || opts.outHeight <= 0) return@runCatching null
                    var sample = 1
                    val maxSide = maxOf(opts.outWidth, opts.outHeight)
                    while (maxSide / sample > maxDimPx) sample *= 2
                    val decOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                    BitmapFactory.decodeFile(file.absolutePath, decOpts)?.asImageBitmap()?.also {
                        localBitmapCache.put(key, it)
                    }
                }.getOrNull()
            }
        } else null
    }
    return bmp
}

@Composable
fun OfflinePlayerScreen(
    episode: EpisodeDownloadMeta,
    playlistFile: File? = null,
    playbackMedia: OfflinePlaybackMedia? = null,
    subtitleFile: File? = null,
    animeMeta: OfflineAnimeMeta,
    episodeDetails: OfflineEpisodeDetails,
    downloadedSiblings: List<EpisodeDownloadMeta>,
    offlinePlayerLayoutJson: String = "",
    onSaveOfflinePlayerLayout: (String) -> Unit = {},
    onSaveResumePos: (String, Long) -> Unit = { _, _ -> },
    onLandscapeChanged: (Boolean) -> Unit = {},
    onSwitchEpisode: (EpisodeDownloadMeta) -> Unit,
    onClose: () -> Unit,
    isInPipMode: Boolean = false,
    onRequestPip: () -> Unit = {},
    onPipStateChanged: ((Boolean, Boolean, Boolean) -> Unit)? = null,
    onRpcPlaybackUpdate: ((Boolean, Double, Double) -> Unit)? = null,
    onRpcClosed: (() -> Unit)? = null,
    autoDeleteWatched: Boolean = false,
    onAutoDeleteWatched: ((String) -> Unit)? = null,
    autoPipEnabled: Boolean = false,
    onToggleAutoPip: (Boolean) -> Unit = {},
    autoPlay: Boolean = true,
    onToggleAutoPlay: (Boolean) -> Unit = {},
    autoNext: Boolean = true,
    onToggleAutoNext: (Boolean) -> Unit = {},
    autoSkipIntroOutro: Boolean = false,
    onToggleAutoSkipIntroOutro: (Boolean) -> Unit = {},
    defaultOfflineAudio: String = com.obitoabyss.reanimex.data.SitePrefs.OFFLINE_AUDIO_FILE,
    defaultOfflineSubs: String = com.obitoabyss.reanimex.data.SitePrefs.OFFLINE_SUBS_AUTO,
    swipeHudStyle: String = com.obitoabyss.reanimex.data.SitePrefs.SWIPE_HUD_VERTICAL,
    onSetSwipeHudStyle: (String) -> Unit = {},
    onVideoBoundsChanged: ((android.graphics.Rect) -> Unit)? = null
) {
    var isLandscape by remember { mutableStateOf(false) }
    var showInfoPage by remember { mutableStateOf(false) }
    var toastMsg by remember { mutableStateOf<String?>(null) }

    val effectiveMedia = remember(playbackMedia, playlistFile) {
        playbackMedia ?: playlistFile?.let { OfflinePlaybackMedia(legacyPlaylistFile = it) }
    }

    val sortedDownloads = remember(downloadedSiblings, episode) {
        (downloadedSiblings + episode)
            .distinctBy { it.episodeKey }
            .sortedWith(compareBy({ it.ep.toDoubleOrNull() ?: Double.MAX_VALUE }, { it.ep }, { it.lang }))
    }
    val currentEpMeta = remember(animeMeta.episodes, episode.ep) {
        val exactDouble = episode.ep.trim().toDoubleOrNull()
        val curInt = if (exactDouble != null && exactDouble % 1.0 == 0.0) exactDouble.toInt() else null
        curInt?.let { epI -> animeMeta.episodes.firstOrNull { it.ep == epI } }
    }
    val curIdx = remember(sortedDownloads, episode.episodeKey) {
        sortedDownloads.indexOfFirst { it.episodeKey == episode.episodeKey }
    }
    val prevDownloaded = if (curIdx > 0) sortedDownloads[curIdx - 1] else null
    val nextDownloaded = if (curIdx >= 0 && curIdx < sortedDownloads.lastIndex) sortedDownloads[curIdx + 1] else null

    LaunchedEffect(toastMsg) {
        if (toastMsg != null) {
            delay(1800L)
            toastMsg = null
        }
    }

    BackHandler(enabled = showInfoPage) {
        showInfoPage = false
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black).blockUnderlyingTouchAndScroll()) {
        if (showInfoPage && !isLandscape && !isInPipMode) {
            OfflineAnimeInfoScreen(
                animeMeta = animeMeta,
                currentEp = episode.ep,
                downloadedCount = sortedDownloads.size,
                onBack = { showInfoPage = false }
            )
        } else {
            val fullVideoMode = isLandscape || isInPipMode
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (fullVideoMode) Modifier else Modifier.statusBarsPadding().navigationBarsPadding().imePadding())
            ) {
                // Top Breadcrumb bar (Home > Anime > Episode X) in portrait mode
                if (!fullVideoMode) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.Outlined.ArrowBack,
                            contentDescription = "Back",
                            tint = TextMuted,
                            modifier = Modifier
                                .size(20.dp)
                                .clickable { onClose() }
                        )
                        Text(
                            "Home",
                            color = TextMuted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.clickable { onClose() }
                        )
                        Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = Color(0xFF52525B), modifier = Modifier.size(12.dp))
                        Text(
                            animeMeta.title.ifBlank { episode.title },
                            color = Color(0xFFD4D4D8),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .clickable { showInfoPage = true }
                        )
                        Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = Color(0xFF52525B), modifier = Modifier.size(12.dp))
                        Text(
                            "Episode ${episode.ep}",
                            color = LimeAccent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }

                // Unified libmpv + libass Player Box
                ReAnimeMpvPlayerBox(
                    episode = episode,
                    playbackMedia = effectiveMedia,
                    subtitleFile = subtitleFile,
                    episodeDetails = episodeDetails,
                    offlinePlayerLayoutJson = offlinePlayerLayoutJson,
                    onSaveOfflinePlayerLayout = onSaveOfflinePlayerLayout,
                    onSaveResumePos = onSaveResumePos,
                    autoDeleteWatched = autoDeleteWatched,
                    onAutoDeleteWatched = onAutoDeleteWatched,
                    autoPipEnabled = autoPipEnabled,
                    onToggleAutoPip = onToggleAutoPip,
                    onVideoBoundsChanged = onVideoBoundsChanged,
                    onLandscapeChanged = { land ->
                        isLandscape = land
                        onLandscapeChanged(land)
                    },
                    isInPipMode = isInPipMode,
                    onRequestPip = onRequestPip,
                    onPipStateChanged = onPipStateChanged,
                    onRpcPlaybackUpdate = onRpcPlaybackUpdate,
                    onRpcClosed = onRpcClosed,
                    autoPlay = autoPlay,
                    autoNext = autoNext,
                    autoSkipIntroOutro = autoSkipIntroOutro,
                    defaultOfflineAudio = defaultOfflineAudio,
                    defaultOfflineSubs = defaultOfflineSubs,
                    swipeHudStyle = swipeHudStyle,
                    onSetSwipeHudStyle = onSetSwipeHudStyle,
                    onEpisodeCompleted = {
                        nextDownloaded?.let {
                            toastMsg = "Playing Episode ${it.ep}..."
                            onSwitchEpisode(it)
                        }
                    },
                    modifier = if (fullVideoMode) {
                        Modifier.fillMaxSize()
                    } else {
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .aspectRatio(16f / 9f)
                    }
                )

                // 1:1 Re:ANIME Portrait Watch Page below the 16:9 Player
                if (!fullVideoMode) {
                    OfflineWatchPageBody(
                        episode = episode,
                        currentEpMeta = currentEpMeta,
                        animeMeta = animeMeta,
                        episodeDetails = episodeDetails,
                        downloadedByNum = sortedDownloads,
                        prevDownloaded = prevDownloaded,
                        nextDownloaded = nextDownloaded,
                        autoPlay = autoPlay,
                        onToggleAutoPlay = onToggleAutoPlay,
                        autoNext = autoNext,
                        onToggleAutoNext = onToggleAutoNext,
                        autoSkipIntroOutro = autoSkipIntroOutro,
                        onToggleAutoSkipIntroOutro = onToggleAutoSkipIntroOutro,
                        onSwitchEpisode = onSwitchEpisode,
                        onShowToast = { toastMsg = it },
                        onOpenInfo = { showInfoPage = true },
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    )
                }
            }
        }

        toastMsg?.let { msg ->
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 28.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xEE11141B))
                    .border(1.dp, LimeAccent.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Text(msg, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun OfflineWatchPageBody(
    episode: EpisodeDownloadMeta,
    currentEpMeta: OfflineEpisodeItem?,
    animeMeta: OfflineAnimeMeta,
    episodeDetails: OfflineEpisodeDetails,
    downloadedByNum: List<EpisodeDownloadMeta>,
    prevDownloaded: EpisodeDownloadMeta?,
    nextDownloaded: EpisodeDownloadMeta?,
    autoPlay: Boolean,
    onToggleAutoPlay: (Boolean) -> Unit,
    autoNext: Boolean,
    onToggleAutoNext: (Boolean) -> Unit,
    autoSkipIntroOutro: Boolean,
    onToggleAutoSkipIntroOutro: (Boolean) -> Unit,
    onSwitchEpisode: (EpisodeDownloadMeta) -> Unit,
    onShowToast: (String) -> Unit,
    onOpenInfo: () -> Unit,
    modifier: Modifier = Modifier
) {
    var searchQuery by remember { mutableStateOf("") }
    var isListView by remember { mutableStateOf(true) }

    // Offline watch page shows ONLY downloaded episodes (preserving decimals & SUB/DUB variants), enriched with any cached titles/thumbnails
    data class OfflineWatchEntry(val download: EpisodeDownloadMeta, val item: OfflineEpisodeItem)
    val duplicateEpStrings = remember(downloadedByNum) {
        downloadedByNum.groupingBy { it.ep.trim() }.eachCount().filterValues { it > 1 }.keys
    }
    val allEpisodes = remember(animeMeta.episodes, downloadedByNum) {
        val cachedByEp = animeMeta.episodes.associateBy { it.ep }
        downloadedByNum.map { dl ->
            val dbl = dl.ep.trim().toDoubleOrNull()
            val intKey = if (dbl != null && dbl % 1.0 == 0.0) dbl.toInt() else null
            val metaItem = intKey?.let { cachedByEp[it] } ?: OfflineEpisodeItem(ep = intKey ?: 0)
            OfflineWatchEntry(dl, metaItem)
        }
    }

    val chunkSize = 100
    val rangeCount = ((allEpisodes.size - 1).coerceAtLeast(0) / chunkSize) + 1
    var selectedRangeIdx by remember(episode.episodeKey, rangeCount) {
        val currentIdx = allEpisodes.indexOfFirst { it.download.episodeKey == episode.episodeKey }.coerceAtLeast(0)
        mutableIntStateOf((currentIdx / chunkSize).coerceIn(0, (rangeCount - 1).coerceAtLeast(0)))
    }

    val filteredEpisodes = remember(allEpisodes, searchQuery, selectedRangeIdx) {
        val q = searchQuery.trim().lowercase()
        val base = if (q.isNotEmpty()) {
            allEpisodes
        } else {
            val start = selectedRangeIdx * chunkSize
            val end = (start + chunkSize).coerceAtMost(allEpisodes.size)
            if (start < allEpisodes.size) allEpisodes.subList(start, end) else emptyList()
        }
        if (q.isEmpty()) base else base.filter {
            it.download.ep.lowercase().contains(q) ||
                it.download.lang.lowercase().contains(q) ||
                it.item.title.lowercase().contains(q)
        }
    }

    val posterBmp = rememberLocalBitmap(animeMeta.posterFile, maxDimPx = 420)
    val chamferShape = remember { CutCornerShape(topStart = 8.dp, bottomEnd = 8.dp) }
    val isDub = episode.lang.equals("dub", ignoreCase = true)

    LazyColumn(
        modifier = modifier.background(ReAnimeBg),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1) 1:1 Native Watchpage Borderless Icon Action Row (OFFLINE indicator + clean outline icons)
        item {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Left: Native-style glowing green square + OFFLINE label (matches "■ 997 WATCHING")
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        modifier = Modifier.padding(start = 2.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(LimeAccent)
                        )
                        Text(
                            text = "OFFLINE",
                            color = Color(0xFFD4D4D8),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.1.sp
                        )
                    }

                    // Right: Clean borderless outline icon buttons (Auto Next, Auto Skip, Prev, Auto Play, Next)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        // 1. Auto Next
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .clickable {
                                    val next = !autoNext
                                    onToggleAutoNext(next)
                                    onShowToast("Auto Next ${if (next) "ON" else "OFF"}")
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Outlined.FastForward,
                                contentDescription = "Auto Next",
                                tint = if (autoNext) LimeAccent else Color(0xFFD4D4D8),
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        // 2. Auto Skip Intro & Outro (Scissors)
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .clickable {
                                    val next = !autoSkipIntroOutro
                                    onToggleAutoSkipIntroOutro(next)
                                    onShowToast("Auto Skip Intro/Outro ${if (next) "ON" else "OFF"}")
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Outlined.ContentCut,
                                contentDescription = "Auto Skip Intro & Outro",
                                tint = if (autoSkipIntroOutro) LimeAccent else Color(0xFFD4D4D8),
                                modifier = Modifier.size(17.dp)
                            )
                        }

                        // 3. Previous Episode
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .alpha(if (prevDownloaded != null) 1f else 0.32f)
                                .clickable(enabled = prevDownloaded != null) {
                                    prevDownloaded?.let(onSwitchEpisode)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Outlined.SkipPrevious,
                                contentDescription = "Previous Episode",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        // 4. Auto Play
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .clickable {
                                    val next = !autoPlay
                                    onToggleAutoPlay(next)
                                    onShowToast("Auto Play ${if (next) "ON" else "OFF"}")
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Outlined.PlayCircleOutline,
                                contentDescription = "Auto Play",
                                tint = if (autoPlay) LimeAccent else Color(0xFFD4D4D8),
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        // 5. Next Episode
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .alpha(if (nextDownloaded != null) 1f else 0.32f)
                                .clickable(enabled = nextDownloaded != null) {
                                    nextDownloaded?.let(onSwitchEpisode)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Outlined.SkipNext,
                                contentDescription = "Next Episode",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }

                // Subtle horizontal divider matching native watchpage
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                        .height(1.dp)
                        .background(Color(0x14FFFFFF))
                )
            }
        }

        // 2) Clean Centered Episode Title (HD-2 pill & outer box completely removed)
        item {
            val epName = currentEpMeta?.title?.trim().orEmpty()
                .takeIf { it.isNotEmpty() && !it.equals("Episode ${episode.ep}", ignoreCase = true) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = "You are watching",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Episode ${episode.ep}",
                        color = LimeAccent,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = epName ?: "Playing offline · Saved locally on device",
                    color = ReAnimeDimText,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }

        // 3) Episodes Header + Range Selector + Downloaded - X + Grid/List Toggle + Search Bar
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Episodes", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Medium)
                        Box(
                            modifier = Modifier
                                .height(26.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(ReAnimeSurface)
                                .border(1.dp, ReAnimeBorder, RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("${allEpisodes.size}", color = TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        if (rangeCount > 1) {
                            val rStart = selectedRangeIdx * chunkSize + 1
                            val rEnd = ((selectedRangeIdx + 1) * chunkSize).coerceAtMost(allEpisodes.size)
                            Box(
                                modifier = Modifier
                                    .height(26.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(ReAnimeSurface)
                                    .border(1.dp, ReAnimeBorder, RoundedCornerShape(6.dp))
                                    .clickable { selectedRangeIdx = (selectedRangeIdx + 1) % rangeCount }
                                    .padding(horizontal = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("$rStart–$rEnd ▾", color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(
                            modifier = Modifier
                                .height(26.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0x2884CC16))
                                .border(1.dp, LimeAccent, RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Saved · ${downloadedByNum.size}",
                                color = LimeAccent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(ReAnimeSurface)
                                .border(1.dp, ReAnimeBorder, RoundedCornerShape(6.dp))
                                .clickable { isListView = !isListView },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isListView) Icons.Outlined.GridView else Icons.Outlined.ViewList,
                                contentDescription = "Toggle View",
                                tint = TextPrimary,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }

                // Search episodes bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(36.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0x0AFFFFFF))
                        .border(1.dp, Color(0x14FFFFFF), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (searchQuery.isEmpty()) Text("Search episodes...", color = ReAnimeDimText, fontSize = 12.sp)
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            singleLine = true,
                            textStyle = TextStyle(color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium),
                            cursorBrush = SolidColor(LimeAccent),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Icon(Icons.Outlined.Search, contentDescription = null, tint = ReAnimeDimText, modifier = Modifier.size(16.dp))
                }
            }
        }

        // 4) Episodes: 1:1 Native List View OR Chamfered 5-Column Box View
        if (isListView) {
            items(filteredEpisodes, key = { it.download.episodeKey }) { entry ->
                val dlMeta = entry.download
                val epItem = entry.item
                val isCurrent = dlMeta.episodeKey == episode.episodeKey
                val isSaved = true
                val thumbBmp = rememberLocalBitmap(epItem.thumbnailFile ?: animeMeta.posterFile, maxDimPx = 320)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isCurrent) Color(0x1C84CC16) else ReAnimeCard)
                        .border(1.dp, if (isCurrent) LimeAccent else ReAnimeBorder, RoundedCornerShape(10.dp))
                        .clickable {
                            if (isCurrent) return@clickable
                            onSwitchEpisode(dlMeta)
                        }
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .width(108.dp)
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(7.dp))
                            .background(ReAnimeSurface),
                        contentAlignment = Alignment.Center
                    ) {
                        if (thumbBmp != null) {
                            Image(bitmap = thumbBmp, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        } else {
                            Text("EP ${dlMeta.ep}", color = ReAnimeDimText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        if (isSaved) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(4.dp)
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(LimeAccent)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("${dlMeta.ep}.", color = TextMuted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Text(
                                text = epItem.title.ifBlank { "Episode ${dlMeta.ep}" },
                                color = if (isCurrent) LimeAccent else TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = epItem.synopsis.ifBlank { "No synopsis yet." },
                            color = ReAnimeDimText,
                            fontSize = 10.5.sp,
                            fontStyle = if (epItem.synopsis.isBlank()) FontStyle.Italic else FontStyle.Normal,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            lineHeight = 14.sp
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val epIsDub = dlMeta.lang.equals("dub", ignoreCase = true)
                            val hasBothAudios = dlMeta.audioTrackCount >= 2
                            Row(
                                modifier = Modifier
                                    .clip(CutCornerShape(topStart = 4.dp, bottomEnd = 4.dp))
                                    .background(if (hasBothAudios || epIsDub) LimeAccent else Color(0xFF27272A))
                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                if (hasBothAudios) {
                                    Icon(
                                        imageVector = Icons.Outlined.ClosedCaption,
                                        contentDescription = "Sub",
                                        tint = Color(0xFF050802),
                                        modifier = Modifier.size(10.dp)
                                    )
                                    Icon(
                                        imageVector = Icons.Outlined.Mic,
                                        contentDescription = "Dub",
                                        tint = Color(0xFF050802),
                                        modifier = Modifier.size(10.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (epIsDub) Icons.Outlined.Mic else Icons.Outlined.ClosedCaption,
                                        contentDescription = null,
                                        tint = if (epIsDub) Color(0xFF050802) else Color.White,
                                        modifier = Modifier.size(10.dp)
                                    )
                                    Text(
                                        text = if (epIsDub) "DUB" else "SUB",
                                        color = if (epIsDub) Color(0xFF050802) else Color.White,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }
                            if (epItem.airDate.isNotBlank()) {
                                Text(epItem.airDate.uppercase(), color = ReAnimeDimText, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        } else {
            val rows = filteredEpisodes.chunked(5)
            itemsIndexed(rows, key = { idx, row -> "${idx}_${row.firstOrNull()?.download?.episodeKey ?: ""}" }) { _, rowItems ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    rowItems.forEach { entry ->
                        val dlMeta = entry.download
                        val isCurrent = dlMeta.episodeKey == episode.episodeKey
                        val isSaved = true
                        val gridLabel = if (dlMeta.ep.trim() in duplicateEpStrings) {
                            "${dlMeta.ep} ${if (dlMeta.lang.equals("dub", true)) "D" else "S"}"
                        } else dlMeta.ep
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .clip(chamferShape)
                                .background(when { isCurrent -> LimeAccent; isSaved -> ReAnimeSurface; else -> Color(0xFF0A0A0C) })
                                .border(1.dp, when { isCurrent -> LimeAccent; isSaved -> Color(0x3384CC16); else -> Color(0x0DFFFFFF) }, chamferShape)
                                .clickable {
                                    if (isCurrent) return@clickable
                                    onSwitchEpisode(dlMeta)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = gridLabel,
                                color = when { isCurrent -> Color(0xFF050802); isSaved -> TextPrimary; else -> ReAnimeDimText },
                                fontSize = if (gridLabel.length > 4) 10.sp else 12.sp,
                                fontWeight = if (isCurrent || isSaved) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1
                            )
                            if (isSaved && !isCurrent) {
                                Box(modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(5.dp).clip(CircleShape).background(LimeAccent))
                            }
                        }
                    }
                    repeat(5 - rowItems.size) { Spacer(modifier = Modifier.weight(1f)) }
                }
            }
        }

        // 5) 1:1 About Anime Section
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
                Text("About Anime", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Medium)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0x6618181B))
                        .border(1.dp, Color(0x0DFFFFFF), RoundedCornerShape(8.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Top) {
                        Box(
                            modifier = Modifier
                                .width(96.dp)
                                .aspectRatio(2f / 3f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(ReAnimeSurface)
                                .border(1.dp, Color(0x1AFFFFFF), RoundedCornerShape(6.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (posterBmp != null) {
                                Image(bitmap = posterBmp, contentDescription = animeMeta.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            } else {
                                Text(animeMeta.title.take(2).uppercase(), color = LimeAccent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(animeMeta.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, lineHeight = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                                listOfNotNull(
                                    animeMeta.type.takeIf { it.isNotBlank() },
                                    animeMeta.duration.takeIf { it.isNotBlank() },
                                    animeMeta.status.takeIf { it.isNotBlank() }
                                ).forEach { badge ->
                                    Box(
                                        modifier = Modifier
                                            .clip(CutCornerShape(topStart = 4.dp, bottomEnd = 4.dp))
                                            .background(Color(0xCC000000))
                                            .border(1.dp, Color(0x1AFFFFFF), CutCornerShape(topStart = 4.dp, bottomEnd = 4.dp))
                                            .padding(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text(badge.uppercase(), color = LimeAccent, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 0.5.sp)
                                    }
                                }
                            }
                            if (animeMeta.synopsis.isNotBlank()) {
                                Text(animeMeta.synopsis, color = Color(0xFFA1A1AA), fontSize = 12.sp, lineHeight = 17.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    if (animeMeta.studio.isNotBlank() || animeMeta.aired.isNotBlank() || animeMeta.genres.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0x66000000))
                                .border(1.dp, Color(0x0DFFFFFF), RoundedCornerShape(6.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (animeMeta.studio.isNotBlank()) MetaLineRow("Studio", animeMeta.studio)
                            if (animeMeta.aired.isNotBlank()) MetaLineRow("Aired", animeMeta.aired)
                            if (animeMeta.genres.isNotEmpty()) MetaLineRow("Genres", animeMeta.genres.joinToString(", "))
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .clip(CutCornerShape(topStart = 8.dp, bottomEnd = 8.dp))
                            .background(Color(0x0DFFFFFF))
                            .border(1.dp, Color(0x1AFFFFFF), CutCornerShape(topStart = 8.dp, bottomEnd = 8.dp))
                            .clickable { onOpenInfo() },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Text("VIEW DETAILS", color = Color(0xFFD4D4D8), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = Color(0xFFA1A1AA), modifier = Modifier.size(14.dp))
                    }
                }
            }
        }

        // 6) 1:1 COMMENTS Header
        item {
            Column(modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                ReDivider()
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)
                ) {
                    Text("COMMENTS", color = Color(0xFFF4F4F5), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Box(modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(LimeAccent).padding(horizontal = 8.dp, vertical = 2.dp)) {
                        Text("${maxOf(episodeDetails.totalCommentCount, episodeDetails.comments.size)}", color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                ReDivider()
            }
        }

        if (episodeDetails.comments.isEmpty()) {
            item {
                Box(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(ReAnimeCard).border(1.dp, ReAnimeBorder, RoundedCornerShape(10.dp)).padding(14.dp)) {
                    Text("No offline comments cached for this episode yet. Newly downloaded episodes automatically save top comments.", color = ReAnimeDimText, fontSize = 11.5.sp)
                }
            }
        } else {
            itemsIndexed(episodeDetails.comments, key = { idx, c -> "${idx}_${c.author}_${c.timeAgo}" }) { _, comment -> OfflineCommentCard(comment) }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun MetaLineRow(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("$label:", color = ReAnimeDimText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Text(value, color = TextPrimary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun OfflineCommentCard(comment: OfflineCommentItem) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(ReAnimeCard)
            .border(1.dp, ReAnimeBorder, RoundedCornerShape(10.dp))
            .padding(11.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier.size(26.dp).clip(CircleShape).background(ReAnimeSurface).border(1.dp, LimeAccent.copy(alpha = 0.45f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(comment.author.take(1).uppercase(), color = LimeAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                Text(comment.author, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                if (comment.rank.isNotBlank()) {
                    Box(modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(Color(0x2284CC16)).padding(horizontal = 5.dp, vertical = 1.dp)) {
                        Text(comment.rank.uppercase(), color = LimeAccent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            if (comment.timeAgo.isNotBlank()) Text(comment.timeAgo.take(16), color = ReAnimeDimText, fontSize = 10.sp)
        }
        Text(comment.body, color = Color(0xFFD4D4D8), fontSize = 12.sp, lineHeight = 17.sp)
        if (comment.likes > 0) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Outlined.ThumbUp, contentDescription = null, tint = ReAnimeDimText, modifier = Modifier.size(12.dp))
                Text("${comment.likes}", color = ReAnimeDimText, fontSize = 10.5.sp)
            }
        }
    }
}

@Composable
private fun OfflineAnimeInfoScreen(
    animeMeta: OfflineAnimeMeta,
    currentEp: String,
    downloadedCount: Int,
    onBack: () -> Unit
) {
    val bannerBmp = rememberLocalBitmap(animeMeta.bannerFile ?: animeMeta.posterFile, maxDimPx = 640)
    val posterBmp = rememberLocalBitmap(animeMeta.posterFile, maxDimPx = 512)
    var expandSynopsis by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(ReAnimeBg),
        contentPadding = PaddingValues(bottom = 28.dp)
    ) {
        // Hero Banner + Centered Poster + Back Button
        item {
            Box(modifier = Modifier.fillMaxWidth().height(290.dp)) {
                if (bannerBmp != null) {
                    Image(
                        bitmap = bannerBmp,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        alpha = 0.32f,
                        modifier = Modifier.fillMaxWidth().height(210.dp)
                    )
                } else {
                    Box(modifier = Modifier.fillMaxWidth().height(210.dp).background(Color(0xFF0E1108)))
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(215.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0x55000000), Color(0xAA000000), ReAnimeBg)
                            )
                        )
                )

                // Back button
                Row(
                    modifier = Modifier
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xB80A0A0C))
                        .border(1.dp, ReAnimeBorder, RoundedCornerShape(999.dp))
                        .clickable { onBack() }
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(Icons.Outlined.ArrowBack, contentDescription = "Back", tint = Color.White, modifier = Modifier.size(15.dp))
                    Text("Back to Watch", color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                }

                // Centered 2:3 Poster
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .width(136.dp)
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(ReAnimeSurface)
                        .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (posterBmp != null) {
                        Image(
                            bitmap = posterBmp,
                            contentDescription = animeMeta.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Text(animeMeta.title.take(2).uppercase(), color = LimeAccent, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Title + Italic Lime Romaji + Continue CTA + Metadata Pills
        item {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = animeMeta.title,
                    color = TextPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center
                )
                if (animeMeta.romaji.isNotBlank()) {
                    Text(
                        text = animeMeta.romaji,
                        color = LimeAccent,
                        fontSize = 12.5.sp,
                        fontStyle = FontStyle.Italic,
                        textAlign = TextAlign.Center
                    )
                }

                // Continue Watching Button
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                        .height(42.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(LimeAccent)
                        .clickable { onBack() },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Outlined.PlayArrow, contentDescription = null, tint = Color(0xFF050802), modifier = Modifier.size(19.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Continue Watching · Ep $currentEp", color = Color(0xFF050802), fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                }

                // Genre Pills
                if (animeMeta.genres.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        animeMeta.genres.forEach { g ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(ReAnimeSurface)
                                    .border(1.dp, ReAnimeBorder, RoundedCornerShape(999.dp))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(g, color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        }

        // Horizontal Info Strip (Type, Episodes, Duration, Status, Aired, Season)
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val strip = listOf(
                    "Type" to animeMeta.type.ifBlank { "TV" },
                    "Episodes" to if (animeMeta.totalEpisodes > 0) "${animeMeta.totalEpisodes}" else "$downloadedCount",
                    "Saved" to "$downloadedCount",
                    "Duration" to animeMeta.duration.ifBlank { "24 min" },
                    "Status" to animeMeta.status.ifBlank { "Offline" },
                    "Aired" to animeMeta.aired.ifBlank { "—" },
                    "Season" to animeMeta.season.ifBlank { "—" }
                )
                strip.forEach { (k, v) ->
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(ReAnimeCard)
                            .border(1.dp, ReAnimeBorder, RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(k.uppercase(), color = ReAnimeDimText, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                        Text(v, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // Expandable Synopsis + Overview Card
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(ReAnimeCard)
                    .border(1.dp, ReAnimeBorder, RoundedCornerShape(12.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("OVERVIEW", color = LimeAccent, fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp)
                Text(
                    text = animeMeta.synopsis.ifBlank { "Offline metadata saved from your Re:ANIME watch session." },
                    color = Color(0xFFD4D4D8),
                    fontSize = 12.5.sp,
                    lineHeight = 19.sp,
                    maxLines = if (expandSynopsis) Int.MAX_VALUE else 5,
                    overflow = TextOverflow.Ellipsis
                )
                if (animeMeta.synopsis.length > 220) {
                    Text(
                        text = if (expandSynopsis) "Show Less" else "Read More",
                        color = LimeAccent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { expandSynopsis = !expandSynopsis }
                    )
                }
                if (animeMeta.studio.isNotBlank()) {
                    MetaLineRow("Studios", animeMeta.studio)
                }
            }
        }
    }
}

@Composable
private fun ArtTopIconButton(isFullscreen: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .size(if (isFullscreen) 32.dp else 28.dp)
            .clip(CircleShape)
            .background(Color(0x88000000))
            .border(1.dp, Color(0x26FFFFFF), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
private fun ArtSkipPill(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(26.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(Color(0x88000000))
            .border(1.dp, Color(0x26FFFFFF), RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
    }
}

private fun formatTimeMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}
