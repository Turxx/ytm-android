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
    modifier: Modifier = Modifier
) {
    val url = remember(thumbs) { thumbUrl(thumbs, 544) }
    val transition = rememberInfiniteTransition(label = "dynamicBackground")
    val loop = if (playing) 9000 else 16000
    val scale by transition.animateFloat(
        initialValue = 1.08f,
        targetValue = 1.22f,
        animationSpec = infiniteRepeatable(tween(loop, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "bgScale"
    )
    val driftX by transition.animateFloat(
        initialValue = -28f,
        targetValue = 28f,
        animationSpec = infiniteRepeatable(tween(loop + 3000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "bgDriftX"
    )
    val driftY by transition.animateFloat(
        initialValue = 22f,
        targetValue = -22f,
        animationSpec = infiniteRepeatable(tween(loop + 5000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "bgDriftY"
    )
    val rotation by transition.animateFloat(
        initialValue = -3f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(tween(loop + 7000, easing = LinearEasing), RepeatMode.Reverse),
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
                    }
                    .blur(60.dp)
            )
        }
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
                val url = remember(thumbs) { thumbUrl(thumbs, 720) }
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
