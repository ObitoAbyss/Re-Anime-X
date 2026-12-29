package com.obitoabyss.reanimex.ui

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import java.util.concurrent.Executors
import kotlin.math.roundToInt
import android.view.WindowManager
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import android.view.Window
import androidx.activity.ComponentDialog
import androidx.activity.OnBackPressedCallback
import androidx.activity.setViewTreeOnBackPressedDispatcherOwner
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.findViewTreeViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/**
 * Holds a blurred full-window snapshot (captured via PixelCopy when a sheet opens) so sheets
 * can blur strictly inside their own rounded clip bounds while the screen above remains sharp.
 */
val LocalSheetBackdropBitmap = compositionLocalOf<ImageBitmap?> { null }

/**
 * Observes Android 12+ (API 31+) SurfaceFlinger cross-window blur availability dynamically
 * (reacts to Battery Saver / OEM blur toggles in real time; returns false on Android < 12).
 */
@Composable
fun rememberLiveWindowBlurAvailable(): Boolean {
    val context = LocalContext.current
    var enabled by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching {
                    context.getSystemService(WindowManager::class.java)?.isCrossWindowBlurEnabled == true
                }.getOrDefault(false)
            } else {
                false
            }
        )
    }
    DisposableEffect(context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val wm = runCatching { context.getSystemService(WindowManager::class.java) }.getOrNull()
            if (wm != null) {
                val listener = java.util.function.Consumer<Boolean> { isEnabled ->
                    enabled = isEnabled
                }
                runCatching { wm.addCrossWindowBlurEnabledListener(listener) }
                onDispose {
                    runCatching { wm.removeCrossWindowBlurEnabledListener(listener) }
                }
            } else {
                onDispose {}
            }
        } else {
            onDispose {}
        }
    }
    return enabled
}

/**
 * Hosts Compose content inside an Android [ComponentDialog] themed with
 * [android.R.style.Theme_Translucent_NoTitleBar] so [Window.isTranslucent] is guaranteed true
 * and Android 12+ SurfaceFlinger [Window.setBackgroundBlurRadius] actually renders live blur.
 */
@Composable
fun TranslucentBlurDialog(
    onDismissRequest: () -> Unit,
    dismissOnBackPress: Boolean = true,
    dismissOnClickOutside: Boolean = true,
    configureWindow: (Window) -> Unit,
    onWindowReady: (Window?) -> Unit = {},
    content: @Composable () -> Unit
) {
    val hostView = LocalView.current
    val parentComposition = rememberCompositionContext()
    val currentOnDismiss = rememberUpdatedState(onDismissRequest)
    val currentContent = rememberUpdatedState(content)
    val currentConfigure = rememberUpdatedState(configureWindow)
    val currentOnReady = rememberUpdatedState(onWindowReady)

    DisposableEffect(hostView, dismissOnBackPress, dismissOnClickOutside) {
        val dialog = ComponentDialog(hostView.context, android.R.style.Theme_Translucent_NoTitleBar)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setCancelable(dismissOnBackPress)
        dialog.setCanceledOnTouchOutside(dismissOnClickOutside)
        dialog.setOnCancelListener { currentOnDismiss.value() }
        dialog.onBackPressedDispatcher.addCallback(
            dialog,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (dismissOnBackPress) currentOnDismiss.value()
                }
            }
        )

        val composeView = ComposeView(hostView.context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setParentCompositionContext(parentComposition)
            setContent { currentContent.value() }
        }
        dialog.setContentView(composeView)

        val win = dialog.window
        if (win != null) {
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(win, false)
            val decor = win.decorView
            decor.setViewTreeLifecycleOwner(hostView.findViewTreeLifecycleOwner())
            decor.setViewTreeViewModelStoreOwner(hostView.findViewTreeViewModelStoreOwner())
            decor.setViewTreeSavedStateRegistryOwner(hostView.findViewTreeSavedStateRegistryOwner())
            decor.setViewTreeOnBackPressedDispatcherOwner(dialog)
            currentConfigure.value(win)
        }

        runCatching { dialog.show() }
        if (win != null) {
            currentConfigure.value(win)
        }
        currentOnReady.value(win)

        onDispose {
            currentOnReady.value(null)
            runCatching { composeView.disposeComposition() }
            runCatching { if (dialog.isShowing) dialog.dismiss() }
        }
    }
}

/**
 * Draws the captured full-window blurred [backdrop] aligned to this composable's live window
 * coordinates. Must be placed inside a clipped container (e.g. `Modifier.clip(sheetShape)`).
 */
@Composable
fun SheetBlurredBackdrop(
    backdrop: ImageBitmap?,
    windowWidthPx: Float,
    windowHeightPx: Float,
    modifier: Modifier = Modifier
) {
    if (backdrop == null || windowWidthPx <= 0f || windowHeightPx <= 0f) return
    var posX by remember { mutableFloatStateOf(0f) }
    var posY by remember { mutableFloatStateOf(0f) }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                val p = coords.positionInWindow()
                posX = p.x
                posY = p.y
            }
    ) {
        drawImage(
            image = backdrop,
            dstOffset = IntOffset((-posX).roundToInt(), (-posY).roundToInt()),
            dstSize = IntSize(windowWidthPx.roundToInt().coerceAtLeast(1), windowHeightPx.roundToInt().coerceAtLeast(1))
        )
    }
}

/**
 * Captures a downscaled snapshot of the entire Activity window (including WebView and any
 * Compose overlays) via hardware-safe PixelCopy (API 26+) and applies a fast stack blur.
 */
private val mainBlurHandler = Handler(Looper.getMainLooper())
private val blurWorkerExecutor = Executors.newSingleThreadExecutor { r ->
    Thread(r, "ReAnimeX-BackdropBlur").apply { isDaemon = true }
}

fun captureWindowBlurredBackdrop(
    activity: Activity,
    downscale: Float = 0.22f,
    blurRadius: Int = 14,
    onCaptured: (ImageBitmap?) -> Unit
) {
    val window = activity.window ?: run { onCaptured(null); return }
    val decor = window.decorView
    val w = decor.width
    val h = decor.height
    if (w <= 0 || h <= 0) {
        onCaptured(null)
        return
    }
    val scaledW = (w * downscale).roundToInt().coerceIn(48, 360)
    val scaledH = (h * downscale).roundToInt().coerceIn(48, 640)
    val bmp = runCatching { Bitmap.createBitmap(scaledW, scaledH, Bitmap.Config.ARGB_8888) }.getOrNull()
    if (bmp == null) {
        onCaptured(null)
        return
    }
    try {
        PixelCopy.request(
            window,
            Rect(0, 0, w, h),
            bmp,
            { result ->
                if (result == PixelCopy.SUCCESS) {
                    blurWorkerExecutor.execute {
                        val blurred = runCatching { fastStackBlurInPlace(bmp, blurRadius) }.getOrDefault(bmp)
                        val img = runCatching { blurred.asImageBitmap() }.getOrNull()
                        mainBlurHandler.post { onCaptured(img) }
                    }
                } else {
                    runCatching { bmp.recycle() }
                    onCaptured(null)
                }
            },
            mainBlurHandler
        )
    } catch (_: Throwable) {
        runCatching { bmp.recycle() }
        onCaptured(null)
    }
}

/**
 * Captures and blurs a tiny window-coordinate rectangle (e.g. behind the floating Settings pill)
 * via PixelCopy so WebView scrolling is never wrapped in an offscreen GraphicsLayer.
 */
/**
 * Captures and blurs a tiny region directly from an underlying View (such as stackContainer / WebView)
 * without capturing Compose overlays on top of it — zero self-capture feedback loop and zero flicker.
 */
fun captureViewRegionBlurredBackdrop(
    view: android.view.View,
    srcRect: Rect,
    downscale: Float = 0.45f,
    blurRadius: Int = 10,
    onCaptured: (ImageBitmap?) -> Unit
) {
    val vw = view.width
    val vh = view.height
    if (vw <= 0 || vh <= 0 || !view.isAttachedToWindow) {
        onCaptured(null)
        return
    }
    val clamped = Rect(
        srcRect.left.coerceIn(0, (vw - 2).coerceAtLeast(0)),
        srcRect.top.coerceIn(0, (vh - 2).coerceAtLeast(0)),
        srcRect.right.coerceIn(1, vw),
        srcRect.bottom.coerceIn(1, vh)
    )
    if (clamped.width() < 4 || clamped.height() < 4) {
        onCaptured(null)
        return
    }
    val scaledW = (clamped.width() * downscale).roundToInt().coerceIn(16, 160)
    val scaledH = (clamped.height() * downscale).roundToInt().coerceIn(16, 160)
    val bmp = runCatching { Bitmap.createBitmap(scaledW, scaledH, Bitmap.Config.ARGB_8888) }.getOrNull()
    if (bmp == null) {
        onCaptured(null)
        return
    }
    val drawn = runCatching {
        val canvas = android.graphics.Canvas(bmp)
        val sx = scaledW.toFloat() / clamped.width().toFloat()
        val sy = scaledH.toFloat() / clamped.height().toFloat()
        canvas.scale(sx, sy)
        canvas.translate(-clamped.left.toFloat(), -clamped.top.toFloat())
        view.draw(canvas)
        true
    }.getOrDefault(false)
    if (!drawn) {
        runCatching { bmp.recycle() }
        onCaptured(null)
        return
    }
    blurWorkerExecutor.execute {
        val blurred = runCatching { fastStackBlurInPlace(bmp, blurRadius) }.getOrDefault(bmp)
        val img = runCatching { blurred.asImageBitmap() }.getOrNull()
        mainBlurHandler.post { onCaptured(img) }
    }
}

fun captureRegionBlurredBackdrop(
    activity: Activity,
    srcRect: Rect,
    downscale: Float = 0.5f,
    blurRadius: Int = 9,
    onCaptured: (ImageBitmap?) -> Unit
) {
    val window = activity.window ?: run { onCaptured(null); return }
    val decor = window.decorView
    val w = decor.width
    val h = decor.height
    if (w <= 0 || h <= 0) {
        onCaptured(null)
        return
    }
    val clamped = Rect(
        srcRect.left.coerceIn(0, (w - 2).coerceAtLeast(0)),
        srcRect.top.coerceIn(0, (h - 2).coerceAtLeast(0)),
        srcRect.right.coerceIn(1, w),
        srcRect.bottom.coerceIn(1, h)
    )
    if (clamped.width() < 4 || clamped.height() < 4) {
        onCaptured(null)
        return
    }
    val scaledW = (clamped.width() * downscale).roundToInt().coerceIn(16, 160)
    val scaledH = (clamped.height() * downscale).roundToInt().coerceIn(16, 160)
    val bmp = runCatching { Bitmap.createBitmap(scaledW, scaledH, Bitmap.Config.ARGB_8888) }.getOrNull()
    if (bmp == null) {
        onCaptured(null)
        return
    }
    try {
        PixelCopy.request(
            window,
            clamped,
            bmp,
            { result ->
                if (result == PixelCopy.SUCCESS) {
                    blurWorkerExecutor.execute {
                        val blurred = runCatching { fastStackBlurInPlace(bmp, blurRadius) }.getOrDefault(bmp)
                        val img = runCatching { blurred.asImageBitmap() }.getOrNull()
                        mainBlurHandler.post { onCaptured(img) }
                    }
                } else {
                    runCatching { bmp.recycle() }
                    onCaptured(null)
                }
            },
            mainBlurHandler
        )
    } catch (_: Throwable) {
        runCatching { bmp.recycle() }
        onCaptured(null)
    }
}

private class BlurScratchBuffers {
    var pix = IntArray(0)
    var r = IntArray(0)
    var g = IntArray(0)
    var b = IntArray(0)
    var vmin = IntArray(0)
    var dv = IntArray(0)
    var dvRadius = -1
    var stack = emptyArray<IntArray>()
}

private val blurScratchBuffers = ThreadLocal.withInitial { BlurScratchBuffers() }

/**
 * Fast O(W*H) Stack Blur in place — runs in ~1-2ms on a 0.22x downscaled bitmap on any Android 8-16 device.
 */
private fun fastStackBlurInPlace(bitmap: Bitmap, radiusInput: Int): Bitmap {
    val radius = radiusInput.coerceIn(1, 25)
    val w = bitmap.width
    val h = bitmap.height
    if (w < 2 || h < 2) return bitmap

    val scratch = blurScratchBuffers.get()!!
    val wh = w * h
    val maxDim = max(w, h)
    val div = radius + radius + 1
    var divsum = (div + 1) shr 1
    divsum *= divsum
    if (scratch.pix.size < wh) scratch.pix = IntArray(wh)
    if (scratch.r.size < wh) scratch.r = IntArray(wh)
    if (scratch.g.size < wh) scratch.g = IntArray(wh)
    if (scratch.b.size < wh) scratch.b = IntArray(wh)
    if (scratch.vmin.size < maxDim) scratch.vmin = IntArray(maxDim)
    val dvSize = 256 * divsum
    if (scratch.dvRadius != radius || scratch.dv.size < dvSize) {
        scratch.dv = IntArray(dvSize) { it / divsum }
        scratch.dvRadius = radius
    }
    if (scratch.stack.size < div) scratch.stack = Array(div) { IntArray(3) }
    val pix = scratch.pix
    val r = scratch.r
    val g = scratch.g
    val b = scratch.b
    val vmin = scratch.vmin
    val dv = scratch.dv
    val stack = scratch.stack
    bitmap.getPixels(pix, 0, w, 0, 0, w, h)

    val wm = w - 1
    val hm = h - 1
    val r1 = radius + 1

    var yw = 0
    var yi = 0
    for (y in 0 until h) {
        var rinsum = 0; var ginsum = 0; var binsum = 0
        var routsum = 0; var goutsum = 0; var boutsum = 0
        var rsum = 0; var gsum = 0; var bsum = 0

        for (i in -radius..radius) {
            val p = pix[yi + min(wm, max(i, 0))]
            val sir = stack[i + radius]
            sir[0] = (p and 0xff0000) shr 16
            sir[1] = (p and 0x00ff00) shr 8
            sir[2] = p and 0x0000ff
            val rbs = r1 - abs(i)
            rsum += sir[0] * rbs
            gsum += sir[1] * rbs
            bsum += sir[2] * rbs
            if (i > 0) {
                rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
            } else {
                routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
            }
        }
        var stackpointer = radius
        for (x in 0 until w) {
            r[yi] = dv[rsum]
            g[yi] = dv[gsum]
            b[yi] = dv[bsum]
            rsum -= routsum; gsum -= goutsum; bsum -= boutsum

            val stackstart = stackpointer - radius + div
            var sir = stack[stackstart % div]
            routsum -= sir[0]; goutsum -= sir[1]; boutsum -= sir[2]

            if (y == 0) vmin[x] = min(x + radius + 1, wm)
            val p = pix[yw + vmin[x]]
            sir[0] = (p and 0xff0000) shr 16
            sir[1] = (p and 0x00ff00) shr 8
            sir[2] = p and 0x0000ff

            rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
            rsum += rinsum; gsum += ginsum; bsum += binsum

            stackpointer = (stackpointer + 1) % div
            sir = stack[stackpointer % div]
            routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
            rinsum -= sir[0]; ginsum -= sir[1]; binsum -= sir[2]
            yi++
        }
        yw += w
    }

    for (x in 0 until w) {
        var rinsum = 0; var ginsum = 0; var binsum = 0
        var routsum = 0; var goutsum = 0; var boutsum = 0
        var rsum = 0; var gsum = 0; var bsum = 0
        var yp = -radius * w
        for (i in -radius..radius) {
            yi = max(0, yp) + x
            val sir = stack[i + radius]
            sir[0] = r[yi]; sir[1] = g[yi]; sir[2] = b[yi]
            val rbs = r1 - abs(i)
            rsum += r[yi] * rbs; gsum += g[yi] * rbs; bsum += b[yi] * rbs
            if (i > 0) {
                rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
            } else {
                routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
            }
            if (i < hm) yp += w
        }
        yi = x
        var stackpointer = radius
        for (y in 0 until h) {
            pix[yi] = (0xff shl 24) or (dv[rsum] shl 16) or (dv[gsum] shl 8) or dv[bsum]
            rsum -= routsum; gsum -= goutsum; bsum -= boutsum

            val stackstart = stackpointer - radius + div
            var sir = stack[stackstart % div]
            routsum -= sir[0]; goutsum -= sir[1]; boutsum -= sir[2]

            if (x == 0) vmin[y] = min(y + r1, hm) * w
            val p = x + vmin[y]
            sir[0] = r[p]; sir[1] = g[p]; sir[2] = b[p]

            rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
            rsum += rinsum; gsum += ginsum; bsum += binsum

            stackpointer = (stackpointer + 1) % div
            sir = stack[stackpointer]
            routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
            rinsum -= sir[0]; ginsum -= sir[1]; binsum -= sir[2]
            yi += w
        }
    }

    bitmap.setPixels(pix, 0, w, 0, 0, w, h)
    return bitmap
}
