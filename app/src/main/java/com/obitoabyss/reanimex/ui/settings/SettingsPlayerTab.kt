package com.obitoabyss.reanimex.ui.settings

import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Forward10
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.Replay10
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import kotlin.math.hypot
import kotlin.math.roundToInt
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obitoabyss.reanimex.data.SitePrefs
import com.obitoabyss.reanimex.ui.theme.DangerRed
import com.obitoabyss.reanimex.ui.theme.LimeAccent
import com.obitoabyss.reanimex.ui.theme.ObsidianBg
import com.obitoabyss.reanimex.ui.theme.ObsidianBorder
import com.obitoabyss.reanimex.ui.theme.ObsidianCard
import com.obitoabyss.reanimex.ui.theme.TextMuted
import com.obitoabyss.reanimex.ui.theme.TextPrimary
import java.io.File
import com.obitoabyss.reanimex.ui.ReDivider
import com.obitoabyss.reanimex.ui.ReSection

@Composable
internal fun SettingsPlayerTab(
    state: SettingsUiState,
    actions: SettingsActions,
    onOpenPipEditor: () -> Unit
) {
    val settings = state.settings
    val hlsCacheBytes = state.hlsCacheBytes
    val hlsPinnedCount = state.hlsPinnedCount
    val hlsHits = state.hlsHits
    val hlsPrefetched = state.hlsPrefetched
    val onUpdateFlags = actions.onUpdateFlags
    val onClearHlsCache = actions.onClearHlsCache
    val onToggleAutoPip = actions.onToggleAutoPip
    val onOpenBatterySettings = actions.onOpenBatterySettings
    val onUpdateOfflineDefaults = actions.onUpdateOfflineDefaults

    var manualUnit by remember(settings.hlsManualUnit) { mutableStateOf(settings.hlsManualUnit) }
    var manualValueText by remember(settings.hlsManualSeconds, settings.hlsManualUnit) {
        mutableStateOf(
            if (settings.hlsManualUnit == SitePrefs.UNIT_MIN)
                (settings.hlsManualSeconds / 60).coerceAtLeast(1).toString()
            else settings.hlsManualSeconds.coerceAtLeast(15).toString()
        )
    }
    var cacheLimitText by remember(settings.hlsCacheLimitMb) { mutableStateOf(settings.hlsCacheLimitMb.toString()) }
    var retentionText by remember(settings.hlsCacheRetentionDays) { mutableStateOf(settings.hlsCacheRetentionDays.toString()) }

    // Intercept showPipEditor = true via callback
    var showPipEditor by remember { mutableStateOf(false) }
    LaunchedEffect(showPipEditor) {
        if (showPipEditor) {
            showPipEditor = false
            onOpenPipEditor()
        }
    }

    ReSection("On-Demand Stream Buffer", Icons.Outlined.Speed) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Background auto-prefetch is disabled to save data. Tap Buffer next to Download on any watch page to preload the current video.",
                color = TextMuted,
                fontSize = 11.5.sp,
                lineHeight = 16.sp
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${formatBytes(hlsCacheBytes)} cached · $hlsHits hits · $hlsPrefetched segments",
                    color = TextMuted,
                    fontSize = 11.sp
                )
                Text(
                    text = "Clear",
                    color = DangerRed,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onClearHlsCache() }
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                )
            }
        }
    }

    ReSection("PiP Controls", Icons.Outlined.PictureInPictureAlt) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showPipEditor = true }
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    Icons.Outlined.PictureInPictureAlt,
                    contentDescription = null,
                    tint = LimeAccent,
                    modifier = Modifier.size(18.dp)
                )
                Column {
                    Text("Customize PiP Controls", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Text(
                        text = if (settings.pipButtons.isEmpty()) "All buttons hidden (clean PiP)"
                        else "${settings.pipButtons.size} active · Drag & drop in mock PiP window",
                        color = TextMuted,
                        fontSize = 11.sp
                    )
                }
            }
            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = TextMuted, modifier = Modifier.size(18.dp))
        }
    }

    ReSection("Offline Player Defaults", Icons.Outlined.Subtitles) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Default Offline Audio", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                UnifiedSegmentedTrack(
                    options = listOf(
                        SitePrefs.OFFLINE_AUDIO_FILE to "File Default",
                        SitePrefs.OFFLINE_AUDIO_SUB to "Japanese",
                        SitePrefs.OFFLINE_AUDIO_DUB to "English"
                    ),
                    selectedKey = settings.defaultOfflineAudio,
                    onSelect = { key -> onUpdateOfflineDefaults(key, null) }
                )
                Text(
                    text = "Overrides the MKV default track on startup, including already-downloaded episodes.",
                    color = TextMuted,
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )
            }
            ReDivider()
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Default Offline Subtitles", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                UnifiedSegmentedTrack(
                    options = listOf(
                        SitePrefs.OFFLINE_SUBS_AUTO to "Smart Auto",
                        SitePrefs.OFFLINE_SUBS_EN to "English",
                        SitePrefs.OFFLINE_SUBS_OFF to "Off"
                    ),
                    selectedKey = settings.defaultOfflineSubs,
                    onSelect = { key -> onUpdateOfflineDefaults(null, key) }
                )
                Text(
                    text = "Smart Auto turns English subs ON for Japanese audio, and Signs & Songs (or Off) for English Dub.",
                    color = TextMuted,
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )
            }
        }
    }


}

@Composable
internal fun PipControlsEditorView(
    activeButtons: List<String>,
    onUpdateButtons: (List<String>) -> Unit,
    onBack: () -> Unit
) {
    val allOptions = listOf(
        Triple(SitePrefs.PIP_BTN_CC, "Subtitles", Icons.Outlined.ClosedCaption),
        Triple(SitePrefs.PIP_BTN_PLAY, "Play / Pause", Icons.Outlined.PlayArrow),
        Triple(SitePrefs.PIP_BTN_FWD10, "+10s", Icons.Outlined.Forward10),
        Triple(SitePrefs.PIP_BTN_BACK10, "-10s", Icons.Outlined.Replay10),
        Triple(SitePrefs.PIP_BTN_MUTE, "Mute", Icons.Outlined.VolumeOff),
        Triple(SitePrefs.PIP_BTN_SKIP85, "+85s Skip", Icons.Outlined.FastForward)
    )
    fun metaFor(id: String) = allOptions.firstOrNull { it.first == id }

    val slots: List<String?> = List(3) { idx -> activeButtons.getOrNull(idx) }

    val density = LocalDensity.current
    val hitRadiusPx = remember(density) { with(density) { 48.dp.toPx() } }
    val halfDragPx = remember(density) { with(density) { 29.dp.toPx() } }
    var containerRootPos by remember { mutableStateOf(Offset.Zero) }
    val slotCenters = remember { mutableStateMapOf<Int, Offset>() }
    var draggingId by remember { mutableStateOf<String?>(null) }
    var draggingFromSlot by remember { mutableIntStateOf(-1) }
    var dragFingerRoot by remember { mutableStateOf(Offset.Zero) }
    var hoveredSlot by remember { mutableIntStateOf(-1) }

    fun findClosestSlot(fingerRoot: Offset): Int {
        var bestIdx = -1
        var bestDist = Float.MAX_VALUE
        slotCenters.forEach { (idx, center) ->
            val d = hypot(fingerRoot.x - center.x, fingerRoot.y - center.y)
            if (d < hitRadiusPx && d < bestDist) {
                bestDist = d
                bestIdx = idx
            }
        }
        return bestIdx
    }

    fun commitSlots(nextSlots: List<String?>) {
        onUpdateButtons(nextSlots.filterNotNull().distinct().take(3))
    }

    fun finishDrag() {
        val id = draggingId
        val from = draggingFromSlot
        val target = hoveredSlot
        draggingId = null
        draggingFromSlot = -1
        hoveredSlot = -1
        if (id == null) return

        val next = slots.toMutableList()
        if (target in 0..2) {
            if (from in 0..2) {
                val displaced = next[target]
                next[target] = id
                next[from] = displaced
            } else {
                val existingIdx = next.indexOf(id)
                if (existingIdx >= 0) next[existingIdx] = null
                next[target] = id
            }
            commitSlots(next)
        } else if (from in 0..2) {
            next[from] = null
            commitSlots(next)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.88f)
            .onGloballyPositioned { containerRootPos = it.positionInRoot() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF141414))
                            .border(1.dp, Color(0x1AFFFFFF), RoundedCornerShape(8.dp))
                            .clickable { onBack() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Outlined.ArrowBack, contentDescription = "Back", tint = TextPrimary, modifier = Modifier.size(16.dp))
                    }
                    Column {
                        Text("PiP Controls", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text("Hold & drag circles into the PiP window (max 3)", color = TextMuted, fontSize = 11.sp)
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF0A0D14))
                    .border(
                        1.dp,
                        if (draggingId != null) LimeAccent.copy(alpha = 0.55f) else Color(0x28FFFFFF),
                        RoundedCornerShape(16.dp)
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("PiP WINDOW PREVIEW", color = LimeAccent, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                    Text("${activeButtons.size} / 3 placed", color = TextMuted, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                }

                Row(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(22.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    slots.forEachIndexed { idx, slotId ->
                        val meta = slotId?.let { metaFor(it) }
                        val isHovered = hoveredSlot == idx && draggingId != null
                        val isOriginDragging = draggingFromSlot == idx && draggingId != null
                        val slotScale by animateFloatAsState(
                            targetValue = if (isHovered) 1.16f else if (isOriginDragging) 0.85f else 1f,
                            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                            label = "pipSlotScale_$idx"
                        )
                        var slotOriginRoot by remember { mutableStateOf(Offset.Zero) }

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.graphicsLayer {
                                scaleX = slotScale
                                scaleY = slotScale
                                alpha = if (isOriginDragging) 0.35f else 1f
                            }
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(54.dp)
                                    .onGloballyPositioned { coords ->
                                        val pos = coords.positionInRoot()
                                        slotOriginRoot = pos
                                        slotCenters[idx] = Offset(
                                            pos.x + coords.size.width / 2f,
                                            pos.y + coords.size.height / 2f
                                        )
                                    }
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            isHovered -> LimeAccent.copy(alpha = 0.24f)
                                            meta != null -> Color(0xCC181C26)
                                            else -> Color(0x5512151E)
                                        }
                                    )
                                    .border(
                                        width = if (isHovered) 2.dp else 1.dp,
                                        color = when {
                                            isHovered -> LimeAccent
                                            meta != null -> Color.White.copy(alpha = 0.22f)
                                            else -> Color.White.copy(alpha = 0.18f)
                                        },
                                        shape = CircleShape
                                    )
                                    .pointerInput(slotId, activeButtons) {
                                        if (slotId != null) {
                                            detectDragGesturesAfterLongPress(
                                                onDragStart = { startOffset ->
                                                    draggingId = slotId
                                                    draggingFromSlot = idx
                                                    dragFingerRoot = slotOriginRoot + startOffset
                                                    hoveredSlot = findClosestSlot(dragFingerRoot)
                                                },
                                                onDrag = { change, dragAmount ->
                                                    change.consume()
                                                    dragFingerRoot += dragAmount
                                                    hoveredSlot = findClosestSlot(dragFingerRoot)
                                                },
                                                onDragEnd = { finishDrag() },
                                                onDragCancel = { finishDrag() }
                                            )
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                if (meta != null) {
                                    Icon(meta.third, contentDescription = meta.second, tint = Color.White, modifier = Modifier.size(24.dp))
                                } else {
                                    Text("Slot ${idx + 1}", color = TextMuted.copy(alpha = 0.7f), fontSize = 9.5.sp, fontWeight = FontWeight.Medium)
                                }
                            }
                            Text(
                                text = meta?.second ?: "Empty",
                                color = if (meta != null) Color(0xFFD4D4D8) else TextMuted.copy(alpha = 0.6f),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }

                Text(
                    text = if (draggingId != null) "Drop on a slot to place · Drop outside to remove" else "Hold a placed icon to move or drag out",
                    color = TextMuted.copy(alpha = 0.85f),
                    fontSize = 10.sp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 10.dp)
                )
            }

            ReSection("Extra Buttons (Hold & Drag to PiP Window)", Icons.Outlined.PictureInPictureAlt) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    allOptions.chunked(3).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            rowItems.forEach { (id, label, icon) ->
                                val isPlaced = id in activeButtons
                                val isDraggingThis = draggingId == id && draggingFromSlot == -1
                                var btnOriginRoot by remember { mutableStateOf(Offset.Zero) }

                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(5.dp),
                                    modifier = Modifier
                                        .width(86.dp)
                                        .graphicsLayer { alpha = if (isDraggingThis) 0.35f else 1f }
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(54.dp)
                                            .onGloballyPositioned { btnOriginRoot = it.positionInRoot() }
                                            .clip(CircleShape)
                                            .background(if (isPlaced) LimeAccent.copy(alpha = 0.18f) else ObsidianCard)
                                            .border(
                                                width = if (isPlaced) 1.5.dp else 1.dp,
                                                color = if (isPlaced) LimeAccent else ObsidianBorder,
                                                shape = CircleShape
                                            )
                                            .clickable {
                                                if (isPlaced) {
                                                    onUpdateButtons(activeButtons.filterNot { it == id })
                                                } else if (activeButtons.size < 3) {
                                                    onUpdateButtons(activeButtons + id)
                                                }
                                            }
                                            .pointerInput(id, activeButtons) {
                                                detectDragGesturesAfterLongPress(
                                                    onDragStart = { startOffset ->
                                                        draggingId = id
                                                        draggingFromSlot = -1
                                                        dragFingerRoot = btnOriginRoot + startOffset
                                                        hoveredSlot = findClosestSlot(dragFingerRoot)
                                                    },
                                                    onDrag = { change, dragAmount ->
                                                        change.consume()
                                                        dragFingerRoot += dragAmount
                                                        hoveredSlot = findClosestSlot(dragFingerRoot)
                                                    },
                                                    onDragEnd = { finishDrag() },
                                                    onDragCancel = { finishDrag() }
                                                )
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = label,
                                            tint = if (isPlaced) LimeAccent else TextPrimary,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                    Text(
                                        text = label,
                                        color = if (isPlaced) LimeAccent else TextPrimary,
                                        fontSize = 10.5.sp,
                                        fontWeight = if (isPlaced) FontWeight.SemiBold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(ObsidianCard)
                        .border(1.dp, DangerRed.copy(alpha = 0.45f), RoundedCornerShape(9.dp))
                        .clickable { onUpdateButtons(emptyList()) }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Clear All", color = DangerRed, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(ObsidianCard)
                        .border(1.dp, ObsidianBorder, RoundedCornerShape(9.dp))
                        .clickable { onUpdateButtons(SitePrefs.DEFAULT_PIP_BUTTONS) }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Reset Default", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        draggingId?.let { activeDragId ->
            metaFor(activeDragId)?.let { meta ->
                val relX = (dragFingerRoot.x - containerRootPos.x - halfDragPx).roundToInt()
                val relY = (dragFingerRoot.y - containerRootPos.y - halfDragPx).roundToInt()
                Box(
                    modifier = Modifier
                        .zIndex(25f)
                        .offset { IntOffset(relX, relY) }
                        .size(58.dp)
                        .graphicsLayer {
                            scaleX = 1.15f
                            scaleY = 1.15f
                            shadowElevation = 18f
                        }
                        .clip(CircleShape)
                        .background(LimeAccent)
                        .border(2.dp, Color.White, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(meta.third, contentDescription = meta.second, tint = ObsidianBg, modifier = Modifier.size(25.dp))
                }
            }
        }
    }
}



