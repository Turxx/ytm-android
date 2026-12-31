package com.ytmrs.android.ui

import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import android.view.Window
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** Small badge shown while the user swipes for brightness or volume. */
data class PlayerGestureIndicator(val label: String, val progress: Float? = null)

/** Current screen brightness for this window, from 0 to 1. */
fun currentScreenBrightness(context: Context, window: Window?): Float {
    val fromWindow = window?.attributes?.screenBrightness ?: -1f
    if (fromWindow >= 0f) return fromWindow.coerceIn(0f, 1f)
    val system = runCatching {
        Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
    }.getOrDefault(128)
    return (system / 255f).coerceIn(0f, 1f)
}

/** Changes brightness for this app window only. Returns the new value. */
fun setScreenBrightness(window: Window?, fraction: Float): Float {
    val value = fraction.coerceIn(0.01f, 1f)
    window?.let { win ->
        runCatching {
            val attrs = win.attributes
            attrs.screenBrightness = value
            win.attributes = attrs
        }
    }
    return value
}

/** Puts back the window brightness from before a swipe. */
fun restoreScreenBrightness(window: Window?, value: Float) {
    window?.let { win ->
        runCatching {
            val attrs = win.attributes
            attrs.screenBrightness = value
            win.attributes = attrs
        }
    }
}

/** System media volume as a fraction from 0 to 1. */
fun currentMediaVolumeFraction(context: Context): Float {
    val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return 0f
    val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    return (am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max).coerceIn(0f, 1f)
}

/** Sets the system media volume from a fraction from 0 to 1. Returns the new fraction. */
fun setMediaVolumeFraction(context: Context, fraction: Float): Float {
    val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return 0f
    val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    val target = (fraction.coerceIn(0f, 1f) * max).roundToInt().coerceIn(0, max)
    runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0) }
    return target.toFloat() / max
}

@Composable
fun PlayerGestureIndicatorBadge(
    indicator: PlayerGestureIndicator?,
    modifier: Modifier = Modifier
) {
    if (indicator == null) return
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color.Black.copy(alpha = 0.72f))
            .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = indicator.label,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium
        )
        val progress = indicator.progress
        if (progress != null) {
            Spacer(Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .width(120.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.28f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress.coerceIn(0f, 1f))
                        .height(4.dp)
                        .background(Color.White)
                )
            }
        }
    }
}
