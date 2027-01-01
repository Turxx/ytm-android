package com.ytmrs.android.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import coil.Coil
import coil.request.ImageRequest
import com.ytmrs.core.Thumb
import com.ytmrs.core.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.pow

/** Colors taken from album art, plus text colors that stay readable on them. */
data class AlbumColors(
    val accent: Color,
    val accentSoft: Color,
    val gradientTop: Color,
    val gradientMid: Color,
    val gradientBottom: Color,
    val onAccent: Color,
    val surfaceTint: Color
)

private fun blend(a: Color, b: Color, t: Float): Color {
    val f = t.coerceIn(0f, 1f)
    return Color(
        red = a.red + (b.red - a.red) * f,
        green = a.green + (b.green - a.green) * f,
        blue = a.blue + (b.blue - a.blue) * f,
        alpha = 1f
    )
}

/** Relative luminance of a color, 0..1. */
private fun luminance(c: Color): Float {
    fun channel(v: Float): Float =
        if (v <= 0.03928f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)
    return 0.2126f * channel(c.red) + 0.7152f * channel(c.green) + 0.0722f * channel(c.blue)
}

/** Pick black or white text for a background, keeping at least 4.5:1. */
private fun readableOn(background: Color): Color {
    val whiteContrast = (1.05f) / (luminance(background) + 0.05f)
    return if (whiteContrast >= 4.5f) Color.White else Color(0xFF141018)
}

/** Highest luminance a background can have while white text keeps 4.5:1. */
private const val WHITE_TEXT_MAX_LUMINANCE = 0.183f

private fun hslColor(hue: Float, sat: Float, light: Float): Color =
    Color(
        ColorUtils.HSLToColor(
            floatArrayOf(hue, sat.coerceIn(0f, 1f), light.coerceIn(0f, 1f))
        )
    )

/**
 * Gradient colour for one hue: keeps the artwork saturation and dims the
 * lightness only as much as needed for readable white text.
 */
private fun gradientColor(hue: Float, sat: Float, desiredLight: Float): Color {
    var light = desiredLight.coerceIn(0.06f, 0.92f)
    var color = hslColor(hue, sat, light)
    while (light > 0.07f && luminance(color) > WHITE_TEXT_MAX_LUMINANCE) {
        light -= 0.01f
        color = hslColor(hue, sat, light)
    }
    return color
}

/** Theme defaults, used when there is no usable album art. */
fun defaultAlbumColors(style: AppThemeStyle): AlbumColors =
    if (style == AppThemeStyle.GLASS) {
        AlbumColors(
            accent = Color(0xFFB7A4FF),
            accentSoft = Color(0xFF8B6CFF),
            gradientTop = Color(0xFF6A5AE8),
            gradientMid = Color(0xFF5443C9),
            gradientBottom = Color(0xFF3A2E96),
            onAccent = Color(0xFF140E2A),
            surfaceTint = Color(0xFF8B6CFF)
        )
    } else {
        AlbumColors(
            accent = Color(0xFFFF0033),
            accentSoft = Color(0xFFFF5C78),
            gradientTop = Color(0xFF1A1014),
            gradientMid = Color(0xFF120D0F),
            gradientBottom = Color(0xFF0E0E10),
            onAccent = Color.White,
            surfaceTint = Color(0xFFFF0033)
        )
    }

/**
 * Full theme palette built from one user-picked colour. Keeps the chosen hue
 * and saturation, makes the accent readable on the dark app, and tints the
 * background gradient and glass surfaces with the same hue.
 */
fun themeColorsFor(seed: Color, style: AppThemeStyle): AlbumColors {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(seed.toArgb(), hsl)
    val hue = hsl[0]
    val sat = hsl[1].coerceIn(0f, 1f)
    val light = hsl[2].coerceIn(0f, 1f)
    val accentSat = maxOf(sat, 0.60f)
    val accent = hslColor(hue, accentSat, light.coerceIn(0.58f, 0.76f))
    val soft = hslColor(hue, maxOf(sat, 0.52f), (light * 0.85f).coerceIn(0.46f, 0.62f))
    if (style == AppThemeStyle.CLASSIC) {
        // Classic keeps the official dark look. Only the accent follows the colour.
        return AlbumColors(
            accent = accent,
            accentSoft = soft,
            gradientTop = Color(0xFF1C1C20),
            gradientMid = Color(0xFF141416),
            gradientBottom = Color(0xFF0E0E10),
            onAccent = readableOn(accent),
            surfaceTint = soft
        )
    }
    val gradientSat = sat.coerceIn(0.45f, 0.90f)
    val top = gradientColor(hue, gradientSat, if (style == AppThemeStyle.GLASS) 0.42f else 0.34f)
    val mid = gradientColor(hue, gradientSat, if (style == AppThemeStyle.GLASS) 0.30f else 0.25f)
    val bottom = gradientColor(hue, gradientSat, if (style == AppThemeStyle.GLASS) 0.20f else 0.15f)
    return AlbumColors(
        accent = accent,
        accentSoft = soft,
        gradientTop = top,
        gradientMid = mid,
        gradientBottom = bottom,
        onAccent = readableOn(accent),
        surfaceTint = soft
    )
}

/** Album art color engine: off the main thread, cached per image URL. */
object AlbumColorEngine {
    private val cache = LruCache<String, AlbumColors>(32)

    fun cached(url: String): AlbumColors? = cache.get(url)

    suspend fun load(context: Context, url: String): AlbumColors? = withContext(Dispatchers.IO) {
        cache.get(url)?.let { return@withContext it }
        val palette = runCatching {
            val req = ImageRequest.Builder(context)
                .data(url)
                .allowHardware(false)
                .size(160)
                .build()
            val drawable = Coil.imageLoader(context).execute(req).drawable
            val bitmap = (drawable as? BitmapDrawable)?.bitmap?.let {
                if (it.config == Bitmap.Config.ARGB_8888) it
                else it.copy(Bitmap.Config.ARGB_8888, false)
            } ?: return@runCatching null
            Palette.from(bitmap).maximumColorCount(12).generate()
        }.getOrNull() ?: return@withContext null
        val result = fromPalette(palette) ?: return@withContext null
        cache.put(url, result)
        result
    }

    private fun fromPalette(palette: Palette): AlbumColors? {
        val swatches = listOfNotNull(
            palette.dominantSwatch,
            palette.vibrantSwatch,
            palette.lightVibrantSwatch,
            palette.darkVibrantSwatch,
            palette.mutedSwatch,
            palette.lightMutedSwatch
        )
        // Skip black, white and grey swatches.
        val swatch = swatches.firstOrNull { s ->
            val hsl = FloatArray(3)
            ColorUtils.colorToHSL(s.rgb, hsl)
            hsl[1] >= 0.16f && hsl[2] >= 0.12f && hsl[2] <= 0.94f
        }
        if (swatch == null) {
            // Art with no strong colour (black and white): use a dark neutral
            // tint from the art instead of the style default.
            val neutral = palette.dominantSwatch ?: palette.mutedSwatch ?: return null
            val hsl = FloatArray(3)
            ColorUtils.colorToHSL(neutral.rgb, hsl)
            val hue = hsl[0]
            val sat = hsl[1].coerceIn(0f, 0.22f)
            val accent = hslColor(hue, sat, 0.82f)
            val soft = hslColor(hue, sat, 0.64f)
            return AlbumColors(
                accent = accent,
                accentSoft = soft,
                gradientTop = gradientColor(hue, sat, 0.36f),
                gradientMid = gradientColor(hue, sat, 0.27f),
                gradientBottom = gradientColor(hue, sat, 0.17f),
                onAccent = readableOn(accent),
                surfaceTint = soft
            )
        }
        val rgb = swatch.rgb
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(rgb, hsl)
        val hue = hsl[0]
        val artSat = hsl[1].coerceIn(0f, 1f)
        // Keep the artwork hue and saturation, so the background really follows
        // the cover colour instead of drifting to a fixed violet.
        val gradientSat = artSat.coerceIn(0.45f, 0.92f)

        // A bright accent from the same hue with at least 4.5:1 text contrast.
        val accentSat = artSat.coerceIn(0.65f, 1f)
        var accent = hslColor(hue, accentSat, 0.64f)
        if (luminance(accent) < 0.24f) accent = hslColor(hue, accentSat, 0.72f)
        val soft = hslColor(hue, artSat.coerceIn(0.55f, 0.90f), 0.52f)
        return AlbumColors(
            accent = accent,
            accentSoft = soft,
            gradientTop = gradientColor(hue, gradientSat, 0.36f),
            gradientMid = gradientColor(hue, gradientSat, 0.27f),
            gradientBottom = gradientColor(hue, gradientSat, 0.17f),
            onAccent = readableOn(accent),
            surfaceTint = soft
        )
    }
}

/** Load album colors for [track] when [enabled]. Keeps old colors until the new ones load. */
@Composable
fun rememberAlbumColors(track: Track?, enabled: Boolean, style: AppThemeStyle): AlbumColors? {
    val context = LocalContext.current
    val url = remember(track?.thumbs) { track?.thumbs?.let { thumbUrlHigh(it) } }
    var colors by remember { mutableStateOf<AlbumColors?>(null) }
    LaunchedEffect(enabled, url) {
        if (!enabled || url.isNullOrBlank()) {
            colors = null
            return@LaunchedEffect
        }
        AlbumColorEngine.cached(url)?.let {
            colors = it
            return@LaunchedEffect
        }
        // Null falls back to the theme default instead of keeping an old song's colours.
        colors = AlbumColorEngine.load(context, url)
    }
    return if (enabled) colors else null
}

/** Load album colors from a list of thumbnails (for album and playlist headers). */
@Composable
fun rememberThumbAlbumColors(thumbs: List<Thumb>, enabled: Boolean = true): AlbumColors? {
    val context = LocalContext.current
    val url = remember(thumbs) { thumbUrl(thumbs, 480) ?: thumbUrl(thumbs, 1) }
    var colors by remember { mutableStateOf<AlbumColors?>(null) }
    LaunchedEffect(enabled, url) {
        if (!enabled || url.isNullOrBlank()) {
            colors = null
            return@LaunchedEffect
        }
        AlbumColorEngine.cached(url)?.let {
            colors = it
            return@LaunchedEffect
        }
        colors = AlbumColorEngine.load(context, url)
    }
    return if (enabled) colors else null
}

/** Animated colors for the theme. Falls back to theme defaults when there is no album color. */
@Composable
fun animateAlbumColors(target: AlbumColors, durationMs: Int = 600): AlbumColors {
    val accent by animateColorAsState(target.accent, tween(durationMs), label = "albumAccent")
    val soft by animateColorAsState(target.accentSoft, tween(durationMs), label = "albumSoft")
    val top by animateColorAsState(target.gradientTop, tween(durationMs), label = "albumTop")
    val mid by animateColorAsState(target.gradientMid, tween(durationMs), label = "albumMid")
    val bottom by animateColorAsState(target.gradientBottom, tween(durationMs), label = "albumBottom")
    val onAccent by animateColorAsState(target.onAccent, tween(durationMs), label = "albumOnAccent")
    val tint by animateColorAsState(target.surfaceTint, tween(durationMs), label = "albumTint")
    return AlbumColors(accent, soft, top, mid, bottom, onAccent, tint)
}

/** Kept so old callers can blend colors if needed. */
internal fun mixColors(a: Color, b: Color, t: Float): Color = blend(a, b, t)
