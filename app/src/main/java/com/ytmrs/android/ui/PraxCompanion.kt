package com.ytmrs.android.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.ytmrs.android.playback.PlaybackManager
import kotlin.math.roundToInt

/**
 * Classic Prax companion for normal screens. It shows a small floating round
 * icon on the right edge. Tap it to open the full companion panel: song
 * suggestions, play next / play now / shuffle, and song requests by voice or
 * text. On the Now Playing screen the same panel is shown inline.
 */
@Composable
fun PraxFloating(playback: PlaybackManager, bottomReserved: Dp = 140.dp) {
    val state = playback.state
    var open by remember { mutableStateOf(false) }
    val density = LocalDensity.current

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wPx = constraints.maxWidth.toFloat()
        val hPx = constraints.maxHeight.toFloat()
        val safe = WindowInsets.safeDrawing
        val topInsetPx = safe.getTop(density).toFloat()
        val bottomInsetPx = safe.getBottom(density).toFloat()
        val marginPx = with(density) { 6.dp.toPx() }
        val sizeDp = 68.dp
        val sizePx = with(density) { sizeDp.toPx() }
        val reservedPx = with(density) { bottomReserved.toPx() }
        val topY = topInsetPx + marginPx
        val bottomY = (hPx - bottomInsetPx - reservedPx - marginPx - sizePx).coerceAtLeast(topY)
        val y = topY + (bottomY - topY) * 0.62f
        val x = (wPx - sizePx - marginPx).coerceAtLeast(0f)

        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 4.dp,
            shadowElevation = 4.dp,
            modifier = Modifier
                .size(sizeDp)
                .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                .clip(CircleShape)
                .clickable { open = true }
        ) {
            Box(contentAlignment = Alignment.Center) {
                DancingCompanion(
                    playing = state.playing,
                    modifier = Modifier.size(sizeDp * 0.88f)
                )
            }
        }
    }

    if (open) {
        Dialog(onDismissRequest = { open = false }) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainer
            ) {
                Box(Modifier.padding(12.dp)) {
                    if (state.current != null) {
                        CompanionBar(
                            playback = playback,
                            companion = "prax",
                            onClose = { open = false }
                        )
                    } else {
                        Text(
                            text = "Play a song first. Then I can suggest the next one.",
                            modifier = Modifier.padding(16.dp),
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 14.sp
                        )
                    }
                }
            }
        }
    }
}
