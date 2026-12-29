package com.obitoabyss.reanimex.ui

import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.Window
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.obitoabyss.reanimex.ui.theme.LimeAccent
import com.obitoabyss.reanimex.ui.theme.TextMuted
import com.obitoabyss.reanimex.ui.theme.TextPrimary
import com.obitoabyss.reanimex.web.ExtensionResolvedEpisode
import com.obitoabyss.reanimex.web.ExtensionStreamType
import kotlinx.coroutines.launch

private val QUALITY_RES_RE = Regex("""(\d{3,4}p)""", RegexOption.IGNORE_CASE)
private val QUALITY_BITRATE_RE = Regex("""(\d+(?:\.\d+)?\s*(?:Mbps|kbps))""", RegexOption.IGNORE_CASE)

/**
 * 1:1 visual and motion match with SettingsSheet:
 * - Blur ON (Android 12+ live window blur): 0x6E06080C glass, 0x33FFFFFF border, 26dp blur, 0.38f dim.
 * - Blur ON (PixelCopy fallback): 0x9606080C glass + SheetBlurredBackdrop + 0x33FFFFFF border + 0x55000000 scrim.
 * - Blur OFF: 0xF2000000 pitch-black (exact SettingsSheet opacity), 0x24FFFFFF border, 0x55000000 scrim.
 * - Spring slide-up entrance (triggered after window attach) and smooth drag-down-to-dismiss.
 */
@Composable
fun QualityUnavailableSheet(
    episodeKey: String,
    title: String,
    ep: String,
    requestedQuality: String,
    options: List<ExtensionResolvedEpisode>,
    hasMoreQueued: Boolean,
    bottomInsetDp: Dp,
    onSelect: (option: ExtensionResolvedEpisode, applyToBatch: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val density = LocalDensity.current
    val sheetScope = rememberCoroutineScope()
    val blurUiActive = LocalBlurUiEnabled.current
    val sheetBackdrop = LocalSheetBackdropBitmap.current
    val liveBlurAvailable = rememberLiveWindowBlurAvailable()
    val useLiveWindowBlur = blurUiActive && liveBlurAvailable

    val surfaceTileBg = if (blurUiActive) Color(0x52080A10) else Color(0xF2000000)

    var applyToBatch by remember(episodeKey) { mutableStateOf(false) }
    var isDismissing by remember(episodeKey) { mutableStateOf(false) }

    val initialOffsetPx = with(density) { 360.dp.toPx() }
    val dismissTargetPx = with(density) { 460.dp.toPx() }
    val dismissThresholdPx = with(density) { 96.dp.toPx() }

    val sheetOffsetY = remember(episodeKey) { Animatable(initialOffsetPx) }
    val scrimAlpha = remember(episodeKey) { Animatable(0f) }

    val animateDismiss: () -> Unit = {
        if (!isDismissing) {
            isDismissing = true
            sheetScope.launch {
                try {
                    launch { scrimAlpha.animateTo(0f, tween(180)) }
                    sheetOffsetY.animateTo(dismissTargetPx, tween(200))
                } finally {
                    onDismiss()
                }
            }
        }
    }

    val animateSelect: (ExtensionResolvedEpisode) -> Unit = { opt ->
        if (!isDismissing) {
            isDismissing = true
            val batchFlag = applyToBatch
            sheetScope.launch {
                try {
                    launch { scrimAlpha.animateTo(0f, tween(160)) }
                    sheetOffsetY.animateTo(dismissTargetPx, tween(175))
                } finally {
                    onSelect(opt, batchFlag)
                }
            }
        }
    }

    val cornerDp = 20.dp
    val sheetShape = RoundedCornerShape(topStart = cornerDp, topEnd = cornerDp)

    val sheetTopDragMod = Modifier.pointerInput(episodeKey) {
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
                    sheetOffsetY.snapTo(next.coerceAtLeast(-48f))
                }
            }
        )
    }

    val sheetNestedScroll = remember(episodeKey, dismissThresholdPx) {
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
                if (dy > 0f) {
                    val next = (sheetOffsetY.value + dy).coerceAtLeast(0f)
                    sheetScope.launch { sheetOffsetY.snapTo(next) }
                    return Offset(0f, dy)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (sheetOffsetY.value > dismissThresholdPx || (sheetOffsetY.value > 32f && available.y > 900f)) {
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

    val sheetBody: @Composable (containerModifier: Modifier, extraBottomPadding: Dp) -> Unit = { containerModifier, extraBottomPadding ->
        Column(
            modifier = containerModifier
                .background(
                    when {
                        useLiveWindowBlur -> Color.Transparent
                        blurUiActive -> Color(0x9606080C)
                        else -> Color(0xF2000000)
                    }
                )
                .nestedScroll(sheetNestedScroll)
                .navigationBarsPadding()
                .padding(
                    start = 18.dp,
                    end = 18.dp,
                    top = 2.dp,
                    bottom = extraBottomPadding + bottomInsetDp.coerceAtLeast(24.dp) + 8.dp
                )
        ) {
            // Interactive Drag Handle + Header Zone (mirrors SettingsSheet 1:1)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(sheetTopDragMod),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp, bottom = 2.dp),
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

                // Compact notice badge
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(LimeAccent.copy(alpha = 0.14f))
                        .border(1.dp, LimeAccent.copy(alpha = 0.42f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 11.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "$requestedQuality not available on Ep $ep",
                        color = LimeAccent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = title,
                        color = TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Pick an available quality to start downloading right away:",
                        color = TextMuted,
                        fontSize = 12.5.sp
                    )
                }
            }

            // Scrollable options + footer body
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 2-column quality tile grid
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    options.chunked(2).forEach { rowOpts ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowOpts.forEach { opt ->
                                val cleanRes = opt.resolution?.let { "${it}p" }
                                    ?: QUALITY_RES_RE.find(opt.quality)?.groupValues?.getOrNull(1)
                                    ?: opt.quality.substringBefore(" ").ifBlank { "Best" }
                                val isDirect = opt.streamType == ExtensionStreamType.DIRECT_FILE
                                val parsedBitrateLabel = QUALITY_BITRATE_RE.find(opt.quality)?.groupValues?.getOrNull(1)
                                val approxMb = opt.bitrate?.takeIf { it > 0 }?.let { bps ->
                                    ((bps.toLong() * 1440L) / 8_000_000L).coerceAtLeast(25L)
                                }
                                val metaText = buildString {
                                    append(if (isDirect) "Direct MKV" else "HLS")
                                    when {
                                        parsedBitrateLabel != null -> append(" · $parsedBitrateLabel")
                                        approxMb != null -> append(" · ~$approxMb MB")
                                    }
                                }
                                Surface(
                                    onClick = { animateSelect(opt) },
                                    shape = RoundedCornerShape(14.dp),
                                    color = surfaceTileBg,
                                    border = BorderStroke(1.dp, LimeAccent.copy(alpha = 0.42f)),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Text(
                                            text = cleanRes,
                                            color = LimeAccent,
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = metaText,
                                            color = TextMuted,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            if (rowOpts.size == 1) {
                                Box(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }

                if (hasMoreQueued) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { applyToBatch = !applyToBatch }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (applyToBatch) LimeAccent else Color.Transparent)
                                .border(
                                    width = 1.5.dp,
                                    color = if (applyToBatch) LimeAccent else TextMuted,
                                    shape = RoundedCornerShape(6.dp)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (applyToBatch) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "Checked",
                                    tint = Color.Black,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                        Text(
                            text = "Auto-pick closest for remaining queued episodes",
                            color = TextMuted,
                            fontSize = 12.5.sp
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "No re-probing needed",
                        color = TextMuted.copy(alpha = 0.78f),
                        fontSize = 12.sp
                    )
                    TextButton(onClick = animateDismiss) {
                        Text(
                            text = "Cancel",
                            color = TextMuted,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }

    if (useLiveWindowBlur) {
        val context = LocalContext.current
        val hostView = LocalView.current
        val cornerPx = with(density) { cornerDp.toPx() }
        val borderPx = with(density) { 1.dp.toPx() }.toInt().coerceAtLeast(1)
        val bottomHidePx = kotlin.math.ceil(cornerPx).toInt()
        val blurPx = with(density) { 26.dp.toPx() }.toInt().coerceIn(36, 76)
        val baseH = hostView.rootView.height.takeIf { it > 0 } ?: context.resources.displayMetrics.heightPixels
        val optionRows = ((options.size + 1) / 2).coerceAtLeast(1)
        val desiredDp = (276 + optionRows * 74 + if (hasMoreQueued) 38 else 0).dp + bottomInsetDp.coerceAtLeast(24.dp)
        val minSheetPx = with(density) { 296.dp.toPx() }.toInt()
        val maxSheetPx = (baseH * 0.78f).toInt().coerceAtLeast(minSheetPx)
        val sheetH = with(density) { desiredDp.toPx() }.toInt().coerceIn(minSheetPx, maxSheetPx)
        var liveWindow by remember(episodeKey) { mutableStateOf<Window?>(null) }

        // Start spring slide-up ONLY once the native blur window is attached so the animation is always visible
        LaunchedEffect(episodeKey, liveWindow) {
            if (liveWindow != null) {
                sheetScope.launch { scrimAlpha.animateTo(1f, tween(220)) }
                sheetOffsetY.animateTo(0f, spring(dampingRatio = 0.84f, stiffness = 420f))
            }
        }

        LaunchedEffect(liveWindow, bottomHidePx, episodeKey) {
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
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    runCatching { win.setBackgroundBlurRadius(blurPx) }
                }
                win.setLayout(WindowManager.LayoutParams.MATCH_PARENT, sheetH + bottomHidePx)
                val lp = win.attributes
                lp.gravity = Gravity.BOTTOM or Gravity.FILL_HORIZONTAL
                lp.width = WindowManager.LayoutParams.MATCH_PARENT
                lp.height = sheetH + bottomHidePx
                lp.y = -bottomHidePx - sheetOffsetY.value.toInt()
                lp.dimAmount = (0.38f * scrimAlpha.value).coerceIn(0f, 0.42f)
                lp.windowAnimations = 0
                win.attributes = lp
            },
            onWindowReady = { liveWindow = it }
        ) {
            sheetBody(Modifier.fillMaxSize(), cornerDp)
        }
    } else {
        Dialog(
            onDismissRequest = animateDismiss,
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            // Clear Android's default dialog dim & fade so our exact SettingsSheet scrim & slide-up play cleanly
            val dialogView = LocalView.current
            SideEffect {
                val win = (dialogView.parent as? DialogWindowProvider)?.window
                if (win != null) {
                    win.setDimAmount(0f)
                    val lp = win.attributes
                    if (lp.windowAnimations != 0) {
                        lp.windowAnimations = 0
                        runCatching { win.attributes = lp }
                    }
                }
            }
            LaunchedEffect(episodeKey) {
                sheetScope.launch { scrimAlpha.animateTo(1f, tween(220)) }
                sheetOffsetY.animateTo(0f, spring(dampingRatio = 0.84f, stiffness = 420f))
            }
            BoxWithConstraints(modifier = Modifier.fillMaxSize().blockUnderlyingTouchAndScroll()) {
                val winW = with(density) { maxWidth.toPx() }
                val winH = with(density) { maxHeight.toPx() }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = scrimAlpha.value }
                        .background(Color(0x55000000))
                        .clickable(onClick = animateDismiss)
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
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
                    sheetBody(Modifier.fillMaxWidth(), 0.dp)
                }
            }
        }
    }
}
