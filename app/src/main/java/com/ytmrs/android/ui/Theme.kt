package com.ytmrs.android.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import com.ytmrs.android.playback.PlaybackManager
import com.ytmrs.core.Track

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

/** Current theme style. Classic keeps the existing layout; Glass uses glass surfaces. */
val LocalThemeStyle = staticCompositionLocalOf { AppThemeStyle.CLASSIC }

/** Glass only: when true, blur is replaced by opaque tinted surfaces. */
val LocalReduceTransparency = compositionLocalOf { false }

/** Active album-art colors (animated). Falls back to the theme defaults. */
val LocalAlbumColors = compositionLocalOf { defaultAlbumColors(AppThemeStyle.CLASSIC) }

/** True when album-art colors are in use for the current song. */
val LocalAdaptiveColorsActive = compositionLocalOf { false }

/** True when the user picked a fixed theme colour; page art colors must not override it. */
val LocalCustomThemeColors = compositionLocalOf { false }

/** Bottom space to keep last list items above the floating mini player and nav. */
val LocalBottomInset = compositionLocalOf { androidx.compose.ui.unit.Dp(0f) }

/** Measured height of the mini player plus navigation bar inset, for detail pages. */
val LocalNowPlayingBottomReserved = compositionLocalOf { androidx.compose.ui.unit.Dp(0f) }

/** Glass tab pages: measured height of both bottom bars plus the navigation bar inset. */
val LocalTabBottomReserved = compositionLocalOf { androidx.compose.ui.unit.Dp(0f) }

/** The current song for the theme (used by screens that need its artwork). */
val LocalCurrentTrack = compositionLocalOf<Track?> { null }

@Composable
fun YtmTheme(
    style: AppThemeStyle = AppThemeStyle.CLASSIC,
    albumColors: AlbumColors? = null,
    reduceTransparency: Boolean = false,
    customColors: Boolean = false,
    content: @Composable () -> Unit
) {
    val defaults = remember(style) { defaultAlbumColors(style) }
    val target = albumColors ?: defaults
    val animated = animateAlbumColors(target, 600)

    val scheme = if (style == AppThemeStyle.GLASS) {
        darkColorScheme(
            primary = animated.accent,
            onPrimary = animated.onAccent,
            primaryContainer = animated.accent.copy(alpha = 0.28f),
            onPrimaryContainer = Color.White,
            secondary = animated.accentSoft,
            onSecondary = Color(0xFF140E2A),
            secondaryContainer = animated.accentSoft.copy(alpha = 0.26f),
            onSecondaryContainer = Color.White,
            tertiary = animated.accentSoft,
            onTertiary = Color(0xFF140E2A),
            tertiaryContainer = animated.accentSoft.copy(alpha = 0.2f),
            onTertiaryContainer = Color.White,
            background = animated.gradientBottom,
            onBackground = Color.White,
            // Album-toned fills for dialogs and sheets (separate windows).
            surface = lerp(animated.gradientBottom, animated.gradientMid, 0.35f),
            onSurface = Color.White,
            surfaceVariant = lerp(animated.gradientBottom, Color.White, 0.14f),
            onSurfaceVariant = Color.White.copy(alpha = 0.84f),
            surfaceTint = animated.accent,
            surfaceContainerLowest = animated.gradientBottom,
            surfaceContainerLow = lerp(animated.gradientBottom, animated.gradientMid, 0.35f),
            surfaceContainer = lerp(animated.gradientBottom, animated.gradientMid, 0.65f),
            surfaceContainerHigh = animated.gradientMid,
            surfaceContainerHighest = lerp(animated.gradientMid, animated.gradientTop, 0.55f),
            outline = Color(0x80FFFFFF),
            outlineVariant = Color(0x40FFFFFF),
            error = Color(0xFFFF8A9A),
            onError = Color(0xFF3A0010),
            errorContainer = Color(0xFF4A1428),
            onErrorContainer = Color(0xFFFFD9DE),
        )
    } else if (albumColors != null && !customColors) {
        // Classic with album colours: solid surfaces tinted from the same artwork
        // palette, so the whole app follows the cover colour.
        YtmDarkColors.copy(
            primary = animated.accent,
            onPrimary = animated.onAccent,
            primaryContainer = animated.accent.copy(alpha = 0.24f),
            onPrimaryContainer = Color(0xFFFFE6EA),
            secondary = animated.accentSoft,
            onSecondary = animated.onAccent,
            secondaryContainer = animated.accentSoft.copy(alpha = 0.24f),
            onSecondaryContainer = Color(0xFFFFE6EA),
            background = animated.gradientBottom,
            surface = lerp(animated.gradientBottom, animated.gradientMid, 0.55f),
            onSurface = Color(0xFFEDEDED),
            surfaceVariant = lerp(animated.gradientMid, animated.gradientTop, 0.55f),
            onSurfaceVariant = Color(0xFFB3B3B8),
            surfaceTint = animated.accent,
            surfaceContainerLowest = animated.gradientBottom,
            surfaceContainerLow = lerp(animated.gradientBottom, animated.gradientMid, 0.45f),
            surfaceContainer = lerp(animated.gradientBottom, animated.gradientMid, 0.80f),
            surfaceContainerHigh = lerp(animated.gradientMid, animated.gradientTop, 0.55f),
            surfaceContainerHighest = lerp(animated.gradientMid, animated.gradientTop, 0.85f),
            outline = lerp(animated.gradientMid, Color.White, 0.22f),
            outlineVariant = lerp(animated.gradientMid, Color.White, 0.12f),
        )
    } else {
        // Classic default and Classic with a fixed theme colour: the official
        // dark theme, with only the accent changed by the fixed colour.
        YtmDarkColors.copy(
            primary = animated.accent,
            onPrimary = animated.onAccent,
            primaryContainer = animated.accent.copy(alpha = 0.24f),
            onPrimaryContainer = Color(0xFFFFE6EA),
            secondary = animated.accentSoft,
            onSecondary = animated.onAccent,
            secondaryContainer = animated.accentSoft.copy(alpha = 0.24f),
            onSecondaryContainer = Color(0xFFFFE6EA),
            surfaceTint = animated.accent,
        )
    }

    CompositionLocalProvider(
        LocalThemeStyle provides style,
        LocalReduceTransparency provides reduceTransparency,
        LocalAlbumColors provides animated,
        LocalAdaptiveColorsActive provides (albumColors != null && !customColors),
        LocalCustomThemeColors provides customColors
    ) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

/**
 * App-level theme: reads the saved style and settings, watches the current song
 * and feeds its album colors into the theme. Playback is not touched.
 */
@Composable
fun YtmAppTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val playback = remember { PlaybackManager.get(context) }
    val track = playback.state.current
    val style by ThemePrefs.styleFlow(context).collectAsState(initial = AppThemeStyle.CLASSIC)
    val matchColors by ThemePrefs.matchColorsFlow(context).collectAsState(initial = true)
    val reduceTransparency by ThemePrefs.reduceTransparencyFlow(context).collectAsState(initial = false)
    val themeColor by ThemePrefs.themeColorFlow(context).collectAsState(initial = null)
    // Classic keeps the official look: fixed dark red theme, no album or
    // manual colour. Colours from art and the theme picker are Glass only.
    val glass = style == AppThemeStyle.GLASS
    val customColors = glass && themeColor != null
    val trackColors = rememberAlbumColors(track, glass && matchColors && !customColors, style)
    val fixedColors = remember(themeColor, style) {
        if (glass) themeColor?.let { themeColorsFor(Color(it), style) } else null
    }
    YtmTheme(
        style = style,
        albumColors = if (glass) (if (customColors) fixedColors else trackColors) else null,
        reduceTransparency = glass && reduceTransparency,
        customColors = customColors
    ) {
        CompositionLocalProvider(LocalCurrentTrack provides track, content = content)
    }
}
