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
    secondary = Color(0xFFFF5C78),
    onSecondary = Color(0xFF3A0A14),
    secondaryContainer = Color(0xFF3A1A20),
    onSecondaryContainer = Color(0xFFFFD9DE),
    tertiary = Color(0xFFFFB4AB),
    onTertiary = Color(0xFF3A0A0A),
    tertiaryContainer = Color(0xFF3A1A1A),
    onTertiaryContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0E0E10),
    onBackground = Color(0xFFEDEDED),
    surface = Color(0xFF18181B),
    onSurface = Color(0xFFEDEDED),
    surfaceVariant = Color(0xFF242428),
    onSurfaceVariant = Color(0xFFB3B3B8),
    surfaceTint = Color(0xFF0E0E10),
    surfaceContainerLowest = Color(0xFF0B0B0D),
    surfaceContainerLow = Color(0xFF121214),
    surfaceContainer = Color(0xFF141416),
    surfaceContainerHigh = Color(0xFF1C1C20),
    surfaceContainerHighest = Color(0xFF242428),
    outline = Color(0xFF3A3A40),
    outlineVariant = Color(0xFF2C2C32),
    error = Color(0xFFFF6B6B),
    onError = Color.White,
    errorContainer = Color(0xFF3A1A1A),
    onErrorContainer = Color(0xFFFFDAD6),
)

@Composable
fun YtmTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = YtmDarkColors, content = content)
}
