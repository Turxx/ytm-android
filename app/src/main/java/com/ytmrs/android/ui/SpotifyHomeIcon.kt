package com.ytmrs.android.ui

import androidx.compose.foundation.Canvas
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.DrawScope

/**
 * Spotify-style Home icon: a solid house with a rounded door cut out.
 * It scales with the size of its modifier.
 */
@Composable
fun SpotifyHomeIcon(
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current
) {
    Canvas(modifier) {
        drawSpotifyHome(tint)
    }
}

/** Spotify-style Library icon: two upright bars and a slanted book. */
@Composable
fun SpotifyLibraryIcon(
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current
) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = w * 0.12f
        val cap = StrokeCap.Round
        for (x in listOf(0.24f, 0.48f)) {
            drawLine(
                color = tint,
                start = Offset(w * x, h * 0.14f),
                end = Offset(w * x, h * 0.86f),
                strokeWidth = stroke,
                cap = cap
            )
        }
        drawLine(
            color = tint,
            start = Offset(w * 0.70f, h * 0.14f),
            end = Offset(w * 0.86f, h * 0.78f),
            strokeWidth = stroke,
            cap = cap
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.86f, h * 0.78f),
            end = Offset(w * 0.74f, h * 0.86f),
            strokeWidth = stroke,
            cap = cap
        )
    }
}

private fun DrawScope.drawSpotifyHome(tint: Color) {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) return

    val house = Path().apply {
        fillType = PathFillType.EvenOdd
        moveTo(w * 0.14f, h * 0.94f)
        lineTo(w * 0.14f, h * 0.48f)
        lineTo(w * 0.04f, h * 0.48f)
        lineTo(w * 0.50f, h * 0.08f)
        lineTo(w * 0.96f, h * 0.48f)
        lineTo(w * 0.86f, h * 0.48f)
        lineTo(w * 0.86f, h * 0.94f)
        close()
        // Rounded door cut out in the middle.
        addRoundRect(
            RoundRect(
                Rect(
                    left = w * 0.39f,
                    top = h * 0.56f,
                    right = w * 0.61f,
                    bottom = h * 0.94f
                ),
                CornerRadius(w * 0.10f, w * 0.10f)
            )
        )
    }
    drawPath(path = house, color = tint)
}
