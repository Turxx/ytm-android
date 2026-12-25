package com.ytmrs.android.ui

import android.content.Context
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.ytmrs.android.lyrics.LyricsBackdrop
import com.ytmrs.core.Thumb

/** Setting for the moving, blurred album-art background. */
object DynamicBackgroundPrefs {
    private const val PREFS = "ytm_prefs"
    private const val KEY = "dynamic_background"

    fun enabled(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY, true)

    fun set(context: Context, on: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY, on).apply()
    }
}

/**
 * Blurred album art that slowly drifts, zooms and turns behind the app while a
 * song plays, with a dark gradient so the text stays easy to read.
 */
@Composable
fun DynamicBackground(
    thumbs: List<Thumb>,
    playing: Boolean,
    modifier: Modifier = Modifier,
    glass: Boolean = false,
    tint: AlbumColors? = null,
    artAlpha: Float = if (glass) 0.75f else 1f,
    overlayTop: Float = 0.88f,
    overlayMid: Float = 0.84f,
    overlayBottom: Float = 0.92f
) {
    // A smaller cover is enough under the heavy blur, and it costs less to draw.
    val url = remember(thumbs) { thumbUrl(thumbs, 360) }
    val transition = rememberInfiniteTransition(label = "dynamicBackground")
    val loop = if (playing) 4200 else 8000
    // Scale stays above ~1.3 so the turned and drifting layer always covers
    // the screen corners and no black edge shows.
    val scale by transition.animateFloat(
        initialValue = 1.32f,
        targetValue = 1.46f,
        animationSpec = infiniteRepeatable(tween(loop, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "bgScale"
    )
    val driftX by transition.animateFloat(
        initialValue = -28f,
        targetValue = 28f,
        animationSpec = infiniteRepeatable(tween((loop * 5 / 4), easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "bgDriftX"
    )
    val driftY by transition.animateFloat(
        initialValue = 22f,
        targetValue = -22f,
        animationSpec = infiniteRepeatable(tween((loop * 3 / 2), easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "bgDriftY"
    )
    val rotation by transition.animateFloat(
        initialValue = -3f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(tween((loop * 9 / 5), easing = LinearEasing), RepeatMode.Reverse),
        label = "bgRotation"
    )
    Box(modifier = modifier) {
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = driftX * density
                        translationY = driftY * density
                        rotationZ = rotation
                        alpha = artAlpha
                    }
                    .blur(32.dp)
            )
        }
        if (glass) {
            // Glass: the moving art shows through the same bright album gradient,
            // so white text keeps 4.5:1 contrast on light and dark artwork.
            val album = tint ?: LocalAlbumColors.current
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                album.gradientTop.copy(alpha = overlayTop),
                                album.gradientMid.copy(alpha = overlayMid),
                                album.gradientBottom.copy(alpha = overlayBottom)
                            )
                        )
                    )
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color(0xB30A0A0D),
                                Color(0xD90A0A0D),
                                Color(0xF50A0A0D)
                            )
                        )
                    )
            )
        }
    }
}

/**
 * The full-screen lyrics background: the moving blurred album cover, a sharp
 * album cover with a dark scrim, or nothing (plain dark background).
 */
@Composable
fun LyricsBackdropBackground(
    backdrop: LyricsBackdrop,
    thumbs: List<Thumb>,
    playing: Boolean,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        when (backdrop) {
            LyricsBackdrop.DYNAMIC -> DynamicBackground(
                thumbs = thumbs,
                playing = playing,
                modifier = Modifier.fillMaxSize()
            )
            LyricsBackdrop.COVER -> {
                val url = remember(thumbs) { thumbUrlHigh(thumbs) }
                if (url != null) {
                    AsyncImage(
                        model = url,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        alpha = 0.85f,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color(0x9908080C),
                                    Color(0xCC08080C),
                                    Color(0xF208080C)
                                )
                            )
                        )
                )
            }
            LyricsBackdrop.NOTHING -> Unit
        }
    }
}
