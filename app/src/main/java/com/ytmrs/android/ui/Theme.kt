package com.ytmrs.android.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val YtmDarkColors = darkColorScheme(
    primary = Color(0xFFFF0033),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF3A1018),
    onPrimaryContainer = Color(0xFFFFD9DE),
    background = Color(0xFF0E0E10),
    onBackground = Color(0xFFEDEDED),
    surface = Color(0xFF18181B),
    onSurface = Color(0xFFEDEDED),
    surfaceVariant = Color(0xFF242428),
    onSurfaceVariant = Color(0xFFB3B3B8),
    surfaceContainer = Color(0xFF141416),
    outline = Color(0xFF3A3A40),
    error = Color(0xFFFF6B6B),
)

@Composable
fun YtmTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = YtmDarkColors, content = content)
}
