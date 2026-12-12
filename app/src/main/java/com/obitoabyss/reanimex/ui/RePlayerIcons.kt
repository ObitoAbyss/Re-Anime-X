package com.obitoabyss.reanimex.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * 1:1 Compose ImageVector equivalents of the 2px-stroke Lucide SVGs used in the
 * online Artplayer (`reanimex_player.js` `SVGS`) so Online and Offline custom
 * player buttons and the Pencil customize icon match pixel-for-pixel.
 */
object RePlayerIcons {

    private val stroke = SolidColor(Color.White)

    val ScreenLock: ImageVector by lazy {
        ImageVector.Builder(
            name = "RePlayerScreenLock",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            // <rect width="16" height="11" x="4" y="11" rx="2" ry="2"/>
            path(
                stroke = stroke,
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(6f, 11f)
                horizontalLineTo(18f)
                arcTo(2f, 2f, 0f, false, true, 20f, 13f)
                verticalLineTo(20f)
                arcTo(2f, 2f, 0f, false, true, 18f, 22f)
                horizontalLineTo(6f)
                arcTo(2f, 2f, 0f, false, true, 4f, 20f)
                verticalLineTo(13f)
                arcTo(2f, 2f, 0f, false, true, 6f, 11f)
                close()
            }
            // <path d="M8 11V7a4 4 0 0 1 8 0v4"/>
            path(
                stroke = stroke,
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(8f, 11f)
                verticalLineTo(7f)
                arcTo(4f, 4f, 0f, false, true, 16f, 7f)
                verticalLineTo(11f)
            }
        }.build()
    }

    val SilentTapPause: ImageVector by lazy {
        ImageVector.Builder(
            name = "RePlayerSilentTapPause",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            // <circle cx="12" cy="12" r="9"/>
            path(
                stroke = stroke,
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(21f, 12f)
                arcTo(9f, 9f, 0f, true, true, 3f, 12f)
                arcTo(9f, 9f, 0f, true, true, 21f, 12f)
                close()
            }
            // <line x1="10" x2="10" y1="15" y2="9"/> <line x1="14" x2="14" y1="15" y2="9"/>
            path(
                stroke = stroke,
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(10f, 15f)
                verticalLineTo(9f)
                moveTo(14f, 15f)
                verticalLineTo(9f)
            }
        }.build()
    }

    val Hold2x: ImageVector by lazy {
        ImageVector.Builder(
            name = "RePlayerHold2x",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            // <polygon points="13 2 3 14 12 14 11 22 21 10 12 10 13 2"/>
            path(
                stroke = stroke,
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(13f, 2f)
                lineTo(3f, 14f)
                horizontalLineTo(12f)
                lineTo(11f, 22f)
                lineTo(21f, 10f)
                horizontalLineTo(12f)
                close()
            }
        }.build()
    }

    val DoubleTapSeek: ImageVector by lazy {
        ImageVector.Builder(
            name = "RePlayerDoubleTapSeek",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            // <polygon points="13 19 22 12 13 5 13 19"/>
            path(
                stroke = stroke,
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(13f, 19f)
                lineTo(22f, 12f)
                lineTo(13f, 5f)
                close()
            }
            // <polygon points="2 19 11 12 2 5 2 19"/>
            path(
                stroke = stroke,
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(2f, 19f)
                lineTo(11f, 12f)
                lineTo(2f, 5f)
                close()
            }
        }.build()
    }

    val SwipeGestures: ImageVector by lazy {
        ImageVector.Builder(
            name = "RePlayerSwipeGestures",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            // <circle cx="12" cy="12" r="4"/>
            path(
                stroke = stroke,
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(16f, 12f)
                arcTo(4f, 4f, 0f, true, true, 8f, 12f)
                arcTo(4f, 4f, 0f, true, true, 16f, 12f)
                close()
            }
            // 8 radial sun rays
            path(
                stroke = stroke,
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 2f); verticalLineTo(4f)
                moveTo(12f, 20f); verticalLineTo(22f)
                moveTo(4.93f, 4.93f); lineTo(6.34f, 6.34f)
                moveTo(17.66f, 17.66f); lineTo(19.07f, 19.07f)
                moveTo(2f, 12f); horizontalLineTo(4f)
                moveTo(20f, 12f); horizontalLineTo(22f)
                moveTo(6.34f, 17.66f); lineTo(4.93f, 19.07f)
                moveTo(19.07f, 4.93f); lineTo(17.66f, 6.34f)
            }
        }.build()
    }

    val AutoPip: ImageVector by lazy {
        ImageVector.Builder(
            name = "RePlayerAutoPip",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            // <rect x="2" y="4" width="20" height="16" rx="2"/>
            path(
                stroke = stroke,
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(4f, 4f)
                horizontalLineTo(20f)
                arcTo(2f, 2f, 0f, false, true, 22f, 6f)
                verticalLineTo(18f)
                arcTo(2f, 2f, 0f, false, true, 20f, 20f)
                horizontalLineTo(4f)
                arcTo(2f, 2f, 0f, false, true, 2f, 18f)
                verticalLineTo(6f)
                arcTo(2f, 2f, 0f, false, true, 4f, 4f)
                close()
            }
            // <rect x="12" y="12" width="7" height="5" rx="1" fill="currentColor" stroke="none"/>
            path(fill = stroke) {
                moveTo(13f, 12f)
                horizontalLineTo(18f)
                arcTo(1f, 1f, 0f, false, true, 19f, 13f)
                verticalLineTo(16f)
                arcTo(1f, 1f, 0f, false, true, 18f, 17f)
                horizontalLineTo(13f)
                arcTo(1f, 1f, 0f, false, true, 12f, 16f)
                verticalLineTo(13f)
                arcTo(1f, 1f, 0f, false, true, 13f, 12f)
                close()
            }
        }.build()
    }

    val Pencil: ImageVector by lazy {
        ImageVector.Builder(
            name = "RePlayerPencil",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            // <path d="M17 3a2.85 2.83 0 1 1 4 4L7.5 20.5 2 22l1.5-5.5Z"/>
            path(
                stroke = stroke,
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(17f, 3f)
                arcTo(2.85f, 2.83f, 0f, true, true, 21f, 7f)
                lineTo(7.5f, 20.5f)
                lineTo(2f, 22f)
                lineTo(3.5f, 16.5f)
                close()
            }
            // <path d="m15 5 4 4"/>
            path(
                stroke = stroke,
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(15f, 5f)
                lineTo(19f, 9f)
            }
        }.build()
    }
}
