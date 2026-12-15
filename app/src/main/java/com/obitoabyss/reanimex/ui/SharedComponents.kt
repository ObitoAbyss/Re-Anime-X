package com.obitoabyss.reanimex.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.platform.LocalHapticFeedback
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obitoabyss.reanimex.ui.theme.LimeAccent
import com.obitoabyss.reanimex.ui.theme.ObsidianBorder
import com.obitoabyss.reanimex.ui.theme.ObsidianCard
import com.obitoabyss.reanimex.ui.theme.ObsidianInputBorder
import com.obitoabyss.reanimex.ui.theme.ObsidianSurface
import com.obitoabyss.reanimex.ui.theme.TextMuted
import com.obitoabyss.reanimex.ui.theme.TextPrimary
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.WindowManager
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.input.VisualTransformation

/**
 * Public shared Re:anime X native Compose design-system primitives.
 * Used across SettingsSheet, DiscordRpcSettingsSheet, OfflinePlayerScreen, and MainActivity.
 */

@Composable
fun ReSection(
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
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = LimeAccent,
                    modifier = Modifier.size(14.dp)
                )
            }
            Text(
                text = title,
                color = TextMuted,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        val blurUiActive = LocalBlurUiEnabled.current
        val sectionBg = if (blurUiActive) Color(0x52080A10) else Color(0xF2000000)
        val sectionBorder = if (blurUiActive) Color(0x28FFFFFF) else ObsidianBorder
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(sectionBg)
                .border(1.dp, sectionBorder, RoundedCornerShape(10.dp))
        ) {
            content()
        }
    }
}

@Composable
fun ReDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(modifier = modifier, thickness = 1.dp, color = Color(0x12FFFFFF))
}

@Composable
fun ReToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = TextMuted, fontSize = 11.sp, lineHeight = 14.sp)
        }
        ReSwitch(
            checked = checked,
            onCheckedChange = null,
            modifier = Modifier.clearAndSetSemantics {}
        )
    }
}

@Composable
fun ReSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier
) {
    val trackColor by animateColorAsState(if (checked) LimeAccent else ObsidianCard, label = "swTrack")
    val thumbOffset by animateDpAsState(if (checked) 16.dp else 2.dp, label = "swThumb")
    val toggleMod = if (onCheckedChange != null) {
        Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
    } else {
        Modifier
    }
    Box(
        modifier = modifier
            .size(width = 36.dp, height = 20.dp)
            .clip(CircleShape)
            .background(trackColor)
            .border(1.dp, if (checked) LimeAccent else ObsidianInputBorder, CircleShape)
            .then(toggleMod),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(16.dp)
                .clip(CircleShape)
                .background(if (checked) Color(0xFF050802) else TextMuted)
        )
    }
}

@Composable
fun ReSegmentPill(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .height(32.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(if (selected) LimeAccent.copy(alpha = 0.16f) else ObsidianCard)
            .border(
                1.dp,
                if (selected) LimeAccent.copy(alpha = 0.55f) else ObsidianBorder,
                RoundedCornerShape(7.dp)
            )
            .semantics {
                role = Role.Button
                this.selected = selected
            }
            .clickable(role = Role.Button) { onClick() }
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (selected) LimeAccent else TextMuted,
            fontSize = 11.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun ReButton(
    text: String,
    primary: Boolean,
    enabled: Boolean = true,
    destructive: Boolean = false,
    accentBg: Color? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val bg = when {
        !enabled -> ObsidianCard
        destructive -> Color(0x28EF4444)
        accentBg != null -> accentBg
        primary -> LimeAccent
        else -> ObsidianCard
    }
    val borderColor = when {
        !enabled -> ObsidianBorder
        destructive -> Color(0x66EF4444)
        accentBg != null -> accentBg
        primary -> Color.Transparent
        else -> ObsidianBorder
    }
    val fg = when {
        !enabled -> TextMuted.copy(alpha = 0.5f)
        destructive -> Color(0xFFFCA5A5)
        accentBg != null && accentBg != LimeAccent -> Color.White
        primary -> Color(0xFF050802)
        else -> TextPrimary
    }
    Box(
        modifier = modifier
            .height(34.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(bg)
            .border(
                width = if (primary && !destructive && accentBg == null) 0.dp else 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(7.dp)
            )
            .clickable(enabled = enabled, role = Role.Button) { onClick() }
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = fg,
            fontSize = 12.sp,
            fontWeight = if (primary || destructive) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun ReInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    keyboardType: KeyboardType = KeyboardType.Text,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(34.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(ObsidianCard)
            .border(1.dp, ObsidianInputBorder, RoundedCornerShape(7.dp))
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        if (value.isEmpty()) {
            Text(
                placeholder,
                color = TextMuted.copy(alpha = 0.65f),
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(color = TextPrimary, fontSize = 12.sp),
            cursorBrush = SolidColor(LimeAccent),
            visualTransformation = visualTransformation,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            keyboardActions = keyboardActions,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

val LocalBlurUiEnabled = compositionLocalOf { false }

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

/**
 * Full-window modal dialog with pixel-aligned [SheetBlurredBackdrop] frosted glass strictly
 * inside the rounded card — guaranteed consistent blur across Xiaomi, Pixel, and Android 10–16.
 */
@Composable
fun ReGlassDialog(
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val blurUiActive = LocalBlurUiEnabled.current
    val liveBlurAvailable = rememberLiveWindowBlurAvailable()
    val useLiveBlur = blurUiActive && liveBlurAvailable
    val inheritedBackdrop = LocalSheetBackdropBitmap.current
    val context = LocalContext.current
    val density = LocalDensity.current
    var capturedBackdrop by remember { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(blurUiActive, useLiveBlur, inheritedBackdrop) {
        if (blurUiActive && !useLiveBlur && inheritedBackdrop == null && capturedBackdrop == null) {
            val act = context.findHostActivity()
            if (act != null) {
                captureWindowBlurredBackdrop(act) { bmp ->
                    capturedBackdrop = bmp
                }
            }
        }
    }

    val effectiveBackdrop = inheritedBackdrop ?: capturedBackdrop
    val cardShape = RoundedCornerShape(16.dp)
    val cardTint = when {
        useLiveBlur -> Color(0x780A0D14)
        blurUiActive && effectiveBackdrop != null -> Color(0x9E080A10)
        else -> Color(0xF2080A10)
    }
    val cardBorder = if (blurUiActive) Color(0x38FFFFFF) else Color(0x22FFFFFF)

    if (useLiveBlur) {
        val cornerPx = with(density) { 16.dp.toPx() }
        val borderPx = with(density) { 1.dp.toPx() }.toInt().coerceAtLeast(1)
        val blurPx = with(density) { 22.dp.toPx() }.toInt().coerceIn(30, 64)
        val screenW = context.resources.displayMetrics.widthPixels
        val targetW = minOf(
            (screenW - with(density) { 48.dp.toPx() }).toInt().coerceAtLeast(240),
            with(density) { 360.dp.toPx() }.toInt()
        )
        TranslucentBlurDialog(
            onDismissRequest = onDismissRequest,
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            configureWindow = { win ->
                win.setFormat(PixelFormat.TRANSLUCENT)
                win.setBackgroundDrawable(
                    GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = cornerPx
                        setColor(0x780A0D14)
                        setStroke(borderPx, 0x38FFFFFF)
                    }
                )
                win.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                win.setDimAmount(0.45f)
                win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
                win.setLayout(targetW, WindowManager.LayoutParams.WRAP_CONTENT)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    runCatching { win.setBackgroundBlurRadius(blurPx) }
                }
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content
            )
        }
    } else {
        Dialog(
            onDismissRequest = onDismissRequest,
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x66000000))
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() },
                        onClick = onDismissRequest
                    ),
                contentAlignment = Alignment.Center
            ) {
                val winW = with(density) { maxWidth.toPx() }
                val winH = with(density) { maxHeight.toPx() }
                Box(
                    modifier = Modifier
                        .padding(horizontal = 24.dp)
                        .widthIn(max = 360.dp)
                        .fillMaxWidth()
                        .imePadding()
                        .clip(cardShape)
                        .clickable(
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() },
                            onClick = {}
                        )
                ) {
                    if (blurUiActive && effectiveBackdrop != null) {
                        SheetBlurredBackdrop(
                            backdrop = effectiveBackdrop,
                            windowWidthPx = winW,
                            windowHeightPx = winH,
                            modifier = Modifier.matchParentSize()
                        )
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(cardTint)
                            .border(1.dp, cardBorder, cardShape)
                            .padding(horizontal = 20.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        content = content
                    )
                }
            }
        }
    }
}

@Composable
fun ReConfirmDialog(
    title: String,
    message: String,
    confirmText: String,
    cancelText: String = "Cancel",
    destructive: Boolean = false,
    icon: ImageVector? = null,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    ReGlassDialog(onDismissRequest = onDismiss) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (destructive) Color(0xFFEF4444) else LimeAccent,
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(title, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
        Text(message, color = TextMuted, fontSize = 12.5.sp, lineHeight = 18.sp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ReButton(text = cancelText, primary = false, onClick = onDismiss)
            ReButton(
                text = confirmText,
                primary = !destructive,
                destructive = destructive,
                onClick = onConfirm
            )
        }
    }
}

/**
 * Parent-owned GPU-accelerated vertical drag-to-reorder state (zero disk writes mid-drag).
 * Tracks real measured item heights via [recordItemHeight] and commits once on [endDrag].
 */
@Stable
class ReVerticalDragReorderState(
    initialKeys: List<String>
) {
    var workingKeys by mutableStateOf(initialKeys)
        private set
    var draggingKey by mutableStateOf<String?>(null)
        private set
    var dragOffsetY by mutableFloatStateOf(0f)
        private set

    private val itemHeightsPx = mutableStateMapOf<String, Float>()
    private var minAllowedIndex: Int = 0
    private var spacingPx: Float = 0f

    fun syncExternalKeys(keys: List<String>) {
        if (draggingKey == null && workingKeys != keys) {
            workingKeys = keys
        }
    }

    fun recordItemHeight(key: String, heightPx: Float) {
        if (heightPx > 4f) itemHeightsPx[key] = heightPx
    }

    fun startDrag(key: String, minIndex: Int, itemSpacingPx: Float) {
        draggingKey = key
        dragOffsetY = 0f
        minAllowedIndex = minIndex.coerceAtLeast(0)
        spacingPx = itemSpacingPx.coerceAtLeast(0f)
    }

    /** Returns true when a slot swap occurred (caller can trigger subtle haptic feedback). */
    fun onDragDelta(key: String, dy: Float, defaultItemHeightPx: Float): Boolean {
        if (draggingKey != key) return false
        dragOffsetY += dy
        val curIdx = workingKeys.indexOf(key)
        if (curIdx < minAllowedIndex) return false
        val pitch = (itemHeightsPx[key] ?: defaultItemHeightPx) + spacingPx
        val threshold = (pitch * 0.52f).coerceAtLeast(18f)
        if (dragOffsetY > threshold && curIdx < workingKeys.lastIndex) {
            val swapped = workingKeys.toMutableList()
            swapped.removeAt(curIdx)
            swapped.add(curIdx + 1, key)
            workingKeys = swapped
            dragOffsetY -= pitch
            return true
        } else if (dragOffsetY < -threshold && curIdx > minAllowedIndex) {
            val swapped = workingKeys.toMutableList()
            swapped.removeAt(curIdx)
            swapped.add(curIdx - 1, key)
            workingKeys = swapped
            dragOffsetY += pitch
            return true
        }
        return false
    }

    fun endDrag(): List<String> {
        val committed = workingKeys.toList()
        draggingKey = null
        dragOffsetY = 0f
        return committed
    }
}

@Composable
fun rememberVerticalDragReorderState(keys: List<String>): ReVerticalDragReorderState {
    val state = remember { ReVerticalDragReorderState(keys) }
    state.syncExternalKeys(keys)
    return state
}

/**
 * Shared vertical drag handle with comfortable 36x44dp touch target, lime active highlight,
 * haptic feedback, and stable `pointerInput(itemKey)` that never cancels mid-drag.
 */
@Composable
fun ReDragHandle(
    itemKey: String,
    isDragging: Boolean,
    onDragStart: () -> Unit,
    onDragDelta: (Float) -> Boolean,
    onDragEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    Box(
        modifier = modifier
            .size(width = 36.dp, height = 44.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (isDragging) LimeAccent.copy(alpha = 0.22f) else Color.Transparent)
            .border(
                1.dp,
                if (isDragging) LimeAccent else Color.Transparent,
                RoundedCornerShape(8.dp)
            )
            .pointerInput(itemKey) {
                detectDragGestures(
                    onDragStart = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onDragStart()
                    },
                    onDragEnd = { onDragEnd() },
                    onDragCancel = { onDragEnd() },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        if (onDragDelta(dragAmount.y)) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Outlined.DragHandle,
            contentDescription = "Drag to reorder",
            tint = if (isDragging) LimeAccent else TextMuted,
            modifier = Modifier.size(18.dp)
        )
    }
}


/**
 * Prevents any touch, drag, or overscroll/fling gesture inside a modal sheet, panel, or overlay
 * from leaking down to an underlying WebView or Compose screen.
 */
@Composable
fun Modifier.blockUnderlyingTouchAndScroll(): Modifier {
    val swallowNestedScroll = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset = available
            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity = available
        }
    }
    return this.nestedScroll(swallowNestedScroll)
}
