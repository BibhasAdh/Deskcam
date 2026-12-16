package com.homelab.deskcam.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** iOS dark-mode system colours, in the same hue order as the previous palette so saved choices map across. */
val AccentColors = listOf(
    Color(0xFF64D2FF), // cyan
    Color(0xFFFF9F0A), // orange
    Color(0xFF30D158), // green
    Color(0xFFFF375F), // pink
    Color(0xFFBF5AF2), // purple
    Color(0xFFFF453A), // red
    Color(0xFFFFFFFF), // white
    Color(0xFF0A84FF), // blue
    Color(0xFFFFD60A), // yellow
)

fun accentFor(index: Int): Color = AccentColors[index.mod(AccentColors.size)]

@Composable
fun DeskCamTheme(accent: Color, content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = accent,
        onPrimary = Color.Black,
        secondary = accent,
        background = Color.Black,
        onBackground = Color(0xFFE6E6E6),
        surface = Color(0xFF0E1116),
        onSurface = Color(0xFFE6E6E6),
        surfaceVariant = Color(0xFF1C2129),
        onSurfaceVariant = Color(0xFFB0B6C0),
        surfaceContainer = Color(0xFF14181F),
        surfaceContainerHigh = Color(0xFF1A1F27),
        surfaceContainerHighest = Color(0xFF222832),
    )
    MaterialTheme(colorScheme = scheme, content = content)
}
