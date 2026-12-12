package com.sourcemusic.app.ui.theme

import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * The Source family look (SourceBots / Great Source AI / Sevz): Great Source lock-screen day sky (#7EC8F0 to
 * #FAD6A0) finishing in soft light peach (#FFD8BE to #FFE5D4), metallic gold trim, pill buttons.
 */
object Sm {
    val SkyTop = Color(0xFF7EC8F0)
    val SkyMid = Color(0xFFFAD6A0)
    val PeachLight = Color(0xFFFFD8BE)
    val PeachBottom = Color(0xFFFFE5D4)
    val Ivory = Color(0xFFFBF7EE)
    val Gold = Color(0xFFD4AF37)
    val Panel = Color(0xF2FFFDF8)
    val Wash = Color(0xB8FFFDF8)
    val Text = Color(0xFF2A1A04)
    val TextSoft = Color(0xFF4A3A22)
    val Icon = Color(0xFF5C4108)
    val Error = Color(0xFFB3261E)
    val LockCardTop = Color(0xD90B1A40)
    val LockCardBottom = Color(0xE6010208)
    val LockTitle = Color(0xFFFAEBC8)
    val LockError = Color(0xFFFF8A8A)
    val KeyLabel = Color(0xFFF3E2B3)

    val TrimColors = listOf(Color(0xFFFFF2B2), Color(0xFFE6BE68), Color(0xFFC89B3C), Color(0xFF8F6B24))
    val GoldFillColors = listOf(Color(0xFFF8E3A0), Color(0xFFE6C46A), Color(0xFFC9A13B))
    val KeyFillColors = listOf(Color(0xFFF3D27A), Color(0xFFD4AF37), Color(0xFFB8902E))

    val sky: Brush get() = Brush.verticalGradient(
        0f to SkyTop, 0.5f to SkyMid, 0.82f to PeachLight, 1f to PeachBottom,
    )
    val goldTrim: Brush get() = Brush.linearGradient(TrimColors)
    val goldFill: Brush get() = Brush.verticalGradient(GoldFillColors)

    val Pill = RoundedCornerShape(50)
    val Card = RoundedCornerShape(28.dp)
    val Row = RoundedCornerShape(24.dp)
}

fun Modifier.goldTrim(shape: Shape, width: Float = 1.5f): Modifier = border(width.dp, Sm.goldTrim, shape)

private val Scheme = lightColorScheme(
    primary = Sm.Gold,
    onPrimary = Sm.Text,
    secondary = Sm.Gold,
    onSecondary = Sm.Text,
    background = Sm.PeachBottom,
    onBackground = Sm.Text,
    surface = Sm.Panel,
    onSurface = Sm.Text,
    surfaceVariant = Sm.Ivory,
    onSurfaceVariant = Sm.TextSoft,
    secondaryContainer = Sm.Ivory,
    onSecondaryContainer = Sm.Text,
    error = Sm.Error,
)

@Composable
fun SourceMusicTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, content = content)
}
