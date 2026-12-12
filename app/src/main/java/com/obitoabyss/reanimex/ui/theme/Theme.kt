package com.obitoabyss.reanimex.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Exact Re:ANIME :root design tokens captured from live site CSS
val ObsidianBg = Color(0xFF000000)         // --background: #000
val ObsidianSurface = Color(0xFF0A0A0A)    // --card / --popover: #0a0a0a
val ObsidianCard = Color(0xFF141414)       // --secondary / --muted: #141414
val ObsidianBorder = Color(0x1AFFFFFF)     // --border: #ffffff1a (10% white hairline)
val ObsidianInputBorder = Color(0x26FFFFFF)// --input: #ffffff26
val LimeAccent = Color(0xFF84CC16)         // --primary: oklch(76.8% .233 130.85)
val CyanAccent = Color(0xFF38BDF8)
val PurpleAccent = Color(0xFFC084FC)
val TextPrimary = Color(0xFFFFFFFF)        // --foreground: #fff
val TextMuted = Color(0xFFA1A1AA)          // --muted-foreground: #a1a1aa
val DangerRed = Color(0xFFEF4444)

private val ReAnimeXDarkScheme = darkColorScheme(
    primary = LimeAccent,
    onPrimary = Color(0xFF050802),
    secondary = CyanAccent,
    onSecondary = Color(0xFF04131C),
    tertiary = PurpleAccent,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = ObsidianSurface,
    onSurface = TextPrimary,
    surfaceVariant = ObsidianCard,
    onSurfaceVariant = TextMuted,
    outline = ObsidianBorder,
    error = DangerRed
)

@Composable
fun ReAnimeXTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ReAnimeXDarkScheme,
        content = content
    )
}
