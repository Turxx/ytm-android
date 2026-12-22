package com.ytmrs.android.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.animateFloatAsState
import kotlin.math.floor

/**
 * Apple Music style next/previous button. The icon is two separate triangles.
 * On next: the front (right) triangle shrinks and fades, the back (left) one
 * slides into its place, and a new one grows in from the left. Previous is the
 * mirror image. A [trigger] change starts the animation; taps restart it
 * smoothly while every tap still calls [onClick].
 */
@Composable
fun SkipButton(
    previous: Boolean,
    trigger: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Color.White,
    buttonSize: Dp = 56.dp,
    iconWidth: Dp = 34.dp,
    iconHeight: Dp = 26.dp
) {
    val view = LocalView.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 1f else 0f, tween(120), label = "skipPress")
    val progress = remember { Animatable(1f) }

    LaunchedEffect(trigger) {
        if (trigger <= 0) return@LaunchedEffect
        val v = progress.value
        val target = floor(v) + 1f
        progress.animateTo(target, spring(dampingRatio = 1f, stiffness = 520f))
        progress.snapTo(target)
    }
    val p = progress.value - floor(progress.value)
    val desc = if (previous) "Previous" else "Next"

    Box(
        modifier = modifier
            .size(buttonSize)
            .clip(CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClickLabel = desc
            ) {
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onClick()
            }
            .semantics { contentDescription = desc },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            if (press > 0.01f) {
                drawCircle(color = tint.copy(alpha = 0.13f * press), radius = size.minDimension * 0.46f)
            }
        }
        Canvas(
            modifier = Modifier
                .size(iconWidth, iconHeight)
                .graphicsLayer { scaleX = if (previous) -1f else 1f }
        ) {
            val w = size.width
            val h = size.height
            val gap = w * 0.12f
            val triW = (w - gap) / 2f
            fun tri(x: Float, width: Float, alpha: Float) {
                if (width <= 0.01f || alpha <= 0.01f) return
                val path = Path().apply {
                    moveTo(x, 0f)
                    lineTo(x + width, h / 2f)
                    lineTo(x, h)
                    close()
                }
                drawPath(path, color = tint, alpha = alpha)
            }
            val leftX = 0f
            val rightX = triW + gap
            // Back (left) triangle slides right into the front place.
            tri(leftX + (rightX - leftX) * p, triW, 1f)
            // New triangle grows in from the left.
            tri(leftX, triW * p, p)
            // Front (right) triangle shrinks and fades out.
            tri(rightX, triW * (1f - p), 1f - p)
        }
    }
}

/** Big play/pause button with a quick scale and crossfade morph. */
@Composable
fun PlayPauseButton(
    playing: Boolean,
    loading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Color.White,
    buttonSize: Dp = 76.dp
) {
    val view = LocalView.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 1f else 0f, tween(120), label = "playPress")
    val target = if (loading) 2 else if (playing) 1 else 0

    Box(
        modifier = modifier
            .size(buttonSize)
            .clip(CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClickLabel = if (playing) "Pause" else "Play"
            ) {
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onClick()
            }
            .semantics { contentDescription = if (playing) "Pause" else "Play" },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            if (press > 0.01f) {
                drawCircle(color = tint.copy(alpha = 0.13f * press), radius = size.minDimension * 0.46f)
            }
        }
        AnimatedContent(
            targetState = target,
            transitionSpec = {
                (fadeIn(tween(130)) + scaleIn(initialScale = 0.6f, animationSpec = tween(160))) togetherWith
                    (fadeOut(tween(100)) + scaleOut(targetScale = 0.6f, animationSpec = tween(120)))
            },
            label = "playPauseMorph"
        ) { t ->
            when (t) {
                2 -> CircularProgressIndicator(
                    modifier = Modifier.size(34.dp),
                    strokeWidth = 3.dp,
                    color = tint
                )
                1 -> Icon(
                    imageVector = Icons.Rounded.Pause,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(46.dp)
                )
                else -> Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(50.dp)
                )
            }
        }
    }
}
