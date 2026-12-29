package com.obitoabyss.reanimex.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obitoabyss.reanimex.ui.theme.LimeAccent
import com.obitoabyss.reanimex.ui.theme.ObsidianBorder
import com.obitoabyss.reanimex.ui.theme.TextMuted
import kotlin.math.roundToInt

/**
 * Global spring-animated, touch-draggable segmented pill bar used across Settings,
 * Download Options, Discord RPC, and Downloads screens.
 */
@Composable
fun ReAnimePillBar(
    options: List<Pair<String, String>>,
    selectedKey: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 36.dp,
    watchlistStyle: Boolean = false
) {
    if (options.isEmpty()) return
    val maxIdx = (options.size - 1).coerceAtLeast(0)
    val selectedIdx = options.indexOfFirst { it.first == selectedKey }.coerceIn(0, maxIdx)
    ReAnimeIconPillBar(
        items = options.map { it.second to null },
        selectedIndex = selectedIdx,
        onSelectIndex = { idx ->
            val key = options.getOrNull(idx)?.first ?: return@ReAnimeIconPillBar
            if (key != selectedKey) onSelect(key)
        },
        modifier = modifier,
        height = height,
        watchlistStyle = watchlistStyle
    )
}

/**
 * Icon-capable, badge-capable, & HorizontalPager-synced version of the global draggable spring pill bar.
 * Dragging only engages when the touch starts on the currently active pill; tapping any tab switches smoothly.
 */
@Composable
fun ReAnimeIconPillBar(
    items: List<Pair<String, ImageVector?>>,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 36.dp,
    livePageFraction: Float? = null,
    livePageFractionProvider: (() -> Float)? = null,
    watchlistStyle: Boolean = false,
    badges: List<Pair<Int, Color>?> = emptyList()
) {
    if (items.isEmpty()) return
    val count = items.size
    val maxIdx = (count - 1).coerceAtLeast(0)
    val clampedIdx = selectedIndex.coerceIn(0, maxIdx)

    val latestSelectedIdx by rememberUpdatedState(clampedIdx)
    val latestOnSelect by rememberUpdatedState(onSelectIndex)
    val latestLiveFraction by rememberUpdatedState(livePageFraction)
    val latestLiveFractionProvider by rememberUpdatedState(livePageFractionProvider)

    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(clampedIdx.toFloat()) }
    val density = LocalDensity.current
    val blurUiActive = LocalBlurUiEnabled.current

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(10.dp))
            .background(if (blurUiActive) Color(0x52080A10) else Color(0xF2000000))
            .border(1.dp, ObsidianBorder, RoundedCornerShape(10.dp))
            .padding(3.dp)
    ) {
        val innerWidth = maxWidth
        val segWidth = innerWidth / count
        val segWidthPx = with(density) { segWidth.toPx() }.coerceAtLeast(1f)
        val edgeSlopPx = with(density) { 6.dp.toPx() }

        val hasStaticFraction = livePageFraction != null
        val hasProvider = livePageFractionProvider != null
        val rawTarget = when {
            isDragging -> segWidth * dragFraction.coerceIn(0f, maxIdx.toFloat())
            hasStaticFraction -> segWidth * livePageFraction!!.coerceIn(0f, maxIdx.toFloat())
            else -> segWidth * clampedIdx
        }

        val animatedOffset by animateDpAsState(
            targetValue = rawTarget,
            animationSpec = spring(
                dampingRatio = 0.78f,
                stiffness = Spring.StiffnessMedium
            ),
            label = "reanimex_global_pill_offset"
        )

        val pillOffset = if (isDragging || hasStaticFraction) rawTarget else animatedOffset

        // Sliding Pill Indicator (Watchlist charcoal fill + lime text, or Settings lime-tinted pill)
        Box(
            modifier = Modifier
                .graphicsLayer {
                    translationX = when {
                        isDragging -> segWidthPx * dragFraction.coerceIn(0f, maxIdx.toFloat())
                        hasProvider -> segWidthPx * (latestLiveFractionProvider?.invoke() ?: clampedIdx.toFloat()).coerceIn(0f, maxIdx.toFloat())
                        else -> pillOffset.toPx()
                    }
                }
                .width(segWidth)
                .fillMaxHeight()
                .clip(RoundedCornerShape(7.dp))
                .background(if (watchlistStyle) Color(0xFF18181B) else LimeAccent.copy(alpha = 0.18f))
                .border(
                    1.dp,
                    if (watchlistStyle) Color(0x14FFFFFF) else LimeAccent.copy(alpha = 0.55f),
                    RoundedCornerShape(7.dp)
                )
        )

        // Interactive Row (Tap any tab, or drag ONLY starting on the currently active pill)
        Row(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(items.size, segWidthPx) {
                    var startedOnActivePill = false
                    detectHorizontalDragGestures(
                        onDragStart = { startOffset ->
                            val currentFrac = (latestLiveFractionProvider?.invoke() ?: latestLiveFraction ?: latestSelectedIdx.toFloat())
                                .coerceIn(0f, maxIdx.toFloat())
                            val pillLeft = currentFrac * segWidthPx - edgeSlopPx
                            val pillRight = (currentFrac + 1f) * segWidthPx + edgeSlopPx
                            if (startOffset.x in pillLeft..pillRight) {
                                startedOnActivePill = true
                                isDragging = true
                                dragFraction = currentFrac
                            } else {
                                startedOnActivePill = false
                                isDragging = false
                            }
                        },
                        onDragEnd = {
                            if (startedOnActivePill) {
                                val target = dragFraction.roundToInt().coerceIn(0, maxIdx)
                                startedOnActivePill = false
                                isDragging = false
                                if (target != latestSelectedIdx) latestOnSelect(target)
                            }
                        },
                        onDragCancel = {
                            startedOnActivePill = false
                            isDragging = false
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            if (!startedOnActivePill) return@detectHorizontalDragGestures
                            change.consume()
                            dragFraction = (dragFraction + dragAmount / segWidthPx).coerceIn(0f, maxIdx.toFloat())
                        }
                    )
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            val activeIdx = when {
                isDragging -> dragFraction.roundToInt().coerceIn(0, maxIdx)
                livePageFraction != null -> livePageFraction.roundToInt().coerceIn(0, maxIdx)
                else -> clampedIdx
            }
            items.forEachIndexed { idx, (label, icon) ->
                val isSelected = idx == activeIdx
                val badge = badges.getOrNull(idx)
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            if (idx != latestSelectedIdx) latestOnSelect(idx)
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    if (icon != null) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = if (isSelected) LimeAccent else TextMuted,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                    }
                    Text(
                        text = label,
                        color = if (isSelected) LimeAccent else TextMuted,
                        fontSize = 11.5.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (badge != null && badge.first > 0) {
                        Spacer(Modifier.width(5.dp))
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(badge.second.copy(alpha = if (isSelected) 0.24f else 0.14f))
                                .padding(horizontal = 5.5.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = "${badge.first}",
                                color = badge.second,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}
