package com.sourcemusic.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val PeachSky = Color(0xFFFFE5D4)
val Background = Color(0xFF0D0D10)
val Surface = Color(0xFF16161C)
val SurfaceHigh = Color(0xFF22222A)
val OnSurfaceMuted = Color(0xFFA8A3AE)

private val DarkScheme = darkColorScheme(
    primary = PeachSky,
    onPrimary = Background,
    secondary = PeachSky,
    onSecondary = Background,
    background = Background,
    onBackground = Color(0xFFF4F1F6),
    surface = Surface,
    onSurface = Color(0xFFF4F1F6),
    surfaceVariant = SurfaceHigh,
    onSurfaceVariant = OnSurfaceMuted,
    secondaryContainer = SurfaceHigh,
    onSecondaryContainer = PeachSky,
)

/** Dark-first: Source Music always renders the dark scheme. */
@Composable
fun SourceMusicTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkScheme, content = content)
}
