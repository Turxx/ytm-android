package com.ytmrs.android.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** True when the Glass theme is active. */
@Composable
fun isGlassTheme(): Boolean = LocalThemeStyle.current == AppThemeStyle.GLASS

/** 1dp rim: 45% white at the top, fading to 5% at the bottom. */
private fun glassRim() = Brush.verticalGradient(
    listOf(
        Color.White.copy(alpha = 0.45f),
        Color.White.copy(alpha = 0.14f),
        Color.White.copy(alpha = 0.05f)
    )
)

/** Soft light on the top edge. */
private fun glassHighlight() = Brush.verticalGradient(
    0f to Color.White.copy(alpha = 0.12f),
    0.42f to Color.Transparent
)

/** Shared translucent tint for glass surfaces. */
private val GlassTint = Color.White

/**
 * Glass surface modifier.
 * - Light translucent white tint and rim (no blur).
 * - "Reduce transparency" on: opaque tinted surface.
 * - [blur] = false: tint and rim only, no blur (for rows).
 * Classic theme returns the modifier untouched.
 */
@Composable
fun Modifier.glassSurface(
    shape: Shape,
    tint: Color = GlassTint,
    strong: Boolean = false,
    radius: Dp = 22.dp,
    blur: Boolean = true,
    shadow: Boolean = true
): Modifier {
    if (LocalThemeStyle.current != AppThemeStyle.GLASS) return this
    val album = LocalAlbumColors.current
    // Default glass tint is white mixed with a little album color, so all
    // surfaces follow the current song.
    val tintBase = if (tint == GlassTint) lerp(Color.White, album.surfaceTint, 0.35f) else tint
    val reduce = LocalReduceTransparency.current
    if (reduce) {
        return this
            .clip(shape)
            .background(lerp(Color(0xFF241C3C), album.accentSoft, 0.22f))
            .border(1.dp, Color.White.copy(alpha = 0.22f), shape)
    }
    val tintAlpha = if (strong) 0.16f else if (blur) 0.12f else 0.10f
    if (!blur) {
        // Light tint and rim only. No blur, for list rows and chips.
        return this
            .clip(shape)
            .background(tintBase.copy(alpha = tintAlpha))
            .background(glassHighlight())
            .border(1.dp, glassRim(), shape)
    }
    return this
        .clip(shape)
        .background(tintBase.copy(alpha = tintAlpha))
        .background(Color(0x22100C20))
        .background(glassHighlight())
        .border(1.dp, glassRim(), shape)
}

/**
 * Glass look for dialogs and sheets. These are separate windows, so the app
 * behind cannot be blurred. Uses the album gradient, light tint, top glow
 * and rim so the panel still looks like glass.
 */
@Composable
fun Modifier.glassSheetBackground(shape: Shape, elevation: Boolean = true): Modifier {
    if (LocalThemeStyle.current != AppThemeStyle.GLASS) return this
    val album = LocalAlbumColors.current
    if (LocalReduceTransparency.current) {
        return this
            .clip(shape)
            .background(lerp(album.gradientBottom, album.accentSoft, 0.22f))
            .border(1.dp, Color.White.copy(alpha = 0.22f), shape)
    }
    return this
        .then(
            if (elevation) Modifier.shadow(
                elevation = 18.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.30f),
                spotColor = Color.Black.copy(alpha = 0.35f)
            ) else Modifier
        )
        .clip(shape)
        .background(
            Brush.verticalGradient(
                0f to album.gradientTop.copy(alpha = 0.92f),
                0.5f to album.gradientMid.copy(alpha = 0.93f),
                1f to album.gradientBottom.copy(alpha = 0.96f)
            )
        )
        .background(
            Brush.radialGradient(
                listOf(Color.White.copy(alpha = 0.16f), Color.Transparent),
                center = androidx.compose.ui.geometry.Offset(180f, 60f),
                radius = 800f
            )
        )
        .background(glassHighlight())
        .border(1.dp, glassRim(), shape)
}

/**
 * Album glass alert dialog. In Glass, the dialog uses the album gradient,
 * light tint, top glow and rim instead of the muted theme surface color.
 */
@Composable
fun AlbumAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    dismissButton: (@Composable () -> Unit)? = null
) {
    val glass = LocalThemeStyle.current == AppThemeStyle.GLASS
    val shape = RoundedCornerShape(28.dp)
    AlertDialog(
        onDismissRequest = onDismissRequest,
        modifier = if (glass) Modifier.glassSheetBackground(shape) else Modifier,
        shape = shape,
        containerColor = if (glass) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = if (glass) Color.White else MaterialTheme.colorScheme.onSurface,
        textContentColor = if (glass) Color.White.copy(alpha = 0.90f) else MaterialTheme.colorScheme.onSurface,
        tonalElevation = if (glass) 0.dp else 6.dp,
        title = title,
        text = text,
        confirmButton = confirmButton,
        dismissButton = dismissButton
    )
}

/** Fill for a bottom sheet: album glass in Glass theme, plain in Classic. */
@Composable
fun sheetContainerColor(): Color {
    if (LocalThemeStyle.current != AppThemeStyle.GLASS) return MaterialTheme.colorScheme.surfaceContainerHigh
    return Color.Transparent
}

/** Default drag handle for Classic bottom sheets. */
@Composable
fun DefaultSheetDragHandle() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .size(width = 38.dp, height = 4.dp)
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
        )
    }
}

/** Content wrapper for bottom sheets: draws the album glass panel and a drag bar. */
@Composable
fun GlassBottomSheetContent(content: @Composable ColumnScope.() -> Unit) {
    if (LocalThemeStyle.current != AppThemeStyle.GLASS) {
        Column(Modifier.fillMaxWidth(), content = content)
        return
    }
    val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .glassSheetBackground(shape, elevation = false)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .padding(top = 10.dp, bottom = 2.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.55f))
            )
        }
        content()
    }
}

/**
 * Light glass for rows, chips and cards: tint, highlight and rim only.
 * No blur, so long lists stay smooth.
 */
@Composable
fun Modifier.glassRow(
    shape: Shape,
    strong: Boolean = false
): Modifier = glassSurface(
    shape = shape,
    tint = GlassTint,
    strong = strong,
    radius = 18.dp,
    blur = false,
    shadow = false
)

/** Rounded glass card used for settings groups. Subtle tint, no heavy border. */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    radius: Dp = 24.dp,
    strong: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            // Tint and rim only: no self-blur inside scrolling pages.
            .glassSurface(shape, tint = GlassTint, strong = strong, radius = radius, blur = false, shadow = false)
            .padding(contentPadding),
        content = content
    )
}

/** Small rounded glass chip or pill. */
@Composable
fun GlassPill(
    modifier: Modifier = Modifier,
    tint: Color = GlassTint,
    strong: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier = modifier
            .glassSurface(shape, tint = tint, strong = strong, radius = 24.dp, blur = false),
        content = content
    )
}

/** Round glass button background. */
@Composable
fun Modifier.glassCircle(
    tint: Color = GlassTint,
    strong: Boolean = false
): Modifier = glassSurface(
    shape = CircleShape,
    tint = tint,
    strong = strong,
    radius = 50.dp,
    blur = false,
    shadow = false
)

/** Small round glass icon button with a 48dp touch target. White icon. */
@Composable
fun GlassCircleIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(50.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .glassCircle(),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = description,
                tint = Color.White.copy(alpha = if (enabled) 0.95f else 0.38f),
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

/** Circle icon button: glass circle in Glass, plain IconButton in Classic. */
@Composable
fun HeaderIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    enabled: Boolean = true
) {
    if (isGlassTheme()) {
        GlassCircleIconButton(icon, description, onClick, enabled)
    } else {
        IconButton(onClick = onClick, enabled = enabled) {
            Icon(
                imageVector = icon,
                contentDescription = description,
                tint = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

/**
 * Bright, soft background gradient. Glass always shows it. Classic only shows
 * it when album colors are on.
 */
@Composable
fun AppBackground(modifier: Modifier = Modifier) {
    val style = LocalThemeStyle.current
    val colors = LocalAlbumColors.current
    val adaptive = LocalAdaptiveColorsActive.current
    if (style != AppThemeStyle.GLASS && !adaptive) return
    Box(
        modifier = modifier.background(
            Brush.verticalGradient(
                0f to colors.gradientTop,
                0.48f to colors.gradientMid,
                1f to colors.gradientBottom
            )
        )
    ) {
        if (style == AppThemeStyle.GLASS) {
            // Soft light blooms like the mockups.
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.08f),
                                Color.Transparent
                            ),
                            center = androidx.compose.ui.geometry.Offset(180f, 120f),
                            radius = 900f
                        )
                    )
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                colors.accent.copy(alpha = 0.18f),
                                Color.Transparent
                            ),
                            center = androidx.compose.ui.geometry.Offset(1000f, 500f),
                            radius = 850f
                        )
                    )
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                colors.accentSoft.copy(alpha = 0.14f),
                                Color.Transparent
                            ),
                            center = androidx.compose.ui.geometry.Offset(120f, 1600f),
                            radius = 900f
                        )
                    )
            )
        }
    }
}

/** Glass preview card used in Appearance settings. */
@Composable
fun ThemePreviewCard(
    style: AppThemeStyle,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(20.dp)
    val accent = if (style == AppThemeStyle.GLASS) Color(0xFFB7A4FF) else Color(0xFFFF0033)
    val bg = if (style == AppThemeStyle.GLASS) {
        listOf(Color(0xFF6A5AE8), Color(0xFF5443C9), Color(0xFF3A2E96))
    } else {
        listOf(Color(0xFF221317), Color(0xFF120D0F), Color(0xFF0E0E10))
    }
    Column(
        modifier = modifier
            .clip(shape)
            .background(Brush.verticalGradient(bg))
            .border(
                if (selected) 2.dp else 1.dp,
                if (selected) accent else Color.White.copy(alpha = 0.30f),
                shape
            )
            .clickableNoRipple(onClick)
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Mini mock screen.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(78.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White.copy(alpha = if (style == AppThemeStyle.GLASS) 0.14f else 0.06f))
                .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                .padding(8.dp)
        ) {
            Box(
                Modifier
                    .fillMaxWidth(0.5f)
                    .height(6.dp)
                    .background(accent, RoundedCornerShape(3.dp))
            )
            Box(
                Modifier
                    .padding(top = 6.dp)
                    .fillMaxWidth()
                    .height(10.dp)
                    .background(Color.White.copy(alpha = 0.24f), RoundedCornerShape(6.dp))
            )
            Box(
                Modifier
                    .padding(top = 6.dp)
                    .fillMaxWidth(0.72f)
                    .height(10.dp)
                    .background(Color.White.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
            )
        }
        Column(Modifier.padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = style.label,
                color = Color.White,
                style = MaterialTheme.typography.titleSmall
            )
            Text(
                text = if (style == AppThemeStyle.GLASS) "Frosted glass" else "Dark red",
                color = Color.White.copy(alpha = 0.78f),
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}

/** Click without the material ripple, for small preview cards. */
private fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier =
    this.clickable(
        interactionSource = MutableInteractionSource(),
        indication = null,
        onClick = onClick
    )
