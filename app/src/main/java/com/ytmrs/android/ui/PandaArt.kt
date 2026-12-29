package com.ytmrs.android.ui

import android.content.Context
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin

/** Animation states of the panda mascot. */
enum class PandaState {
    CLINGING, WAVING, CLIMBING_DOWN, WALKING, STANDING, ASKING
}

/**
 * Returns false when the system "Remove animations" setting is on.
 * The mascot then stays still instead of animating.
 */
fun animationsEnabledNow(context: Context): Boolean = runCatching {
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f
    ) != 0f
}.getOrDefault(true)

/**
 * The panda mascot, drawn with layered vectors (hat, head, ears, face, body,
 * arms, legs, glasses, shadow). It matches the reference illustration: slate
 * nightcap with a white folded brim, white belly with jagged fur, pink toe pads.
 *
 * [pose] picks the body motion, [onTimeline] gives the standing pose used on
 * the Now Playing seek bar, [hat] = false gives the morning look and [glasses]
 * adds round glasses.
 *
 * [clock] and [cycle] are read inside the draw phase, so changing them only
 * redraws the Canvas and does not recompose the parent.
 */
@Composable
fun PandaMascot(
    pose: PandaState,
    modifier: Modifier = Modifier,
    clock: () -> Float = { 0f },
    cycle: () -> Float = { 0f },
    hat: Boolean = true,
    glasses: Boolean = false,
    onTimeline: Boolean = false,
    mirror: Boolean = false,
    showShadow: Boolean = false,
    forceBlink: Boolean = false,
) {
    Canvas(modifier.graphicsLayer()) {
        val t = clock()
        val cyc = cycle()
        val u = size.minDimension / 100f
        val ox = (size.width - 100f * u) / 2f
        val oy = (size.height - 100f * u) / 2f

        val outline = Color(0xFF1F212B)
        val slate = Color(0xFF595F6F)
        val slateDark = Color(0xFF4C5162)
        val slateLight = Color(0xFF70768A)
        val slateDeep = Color(0xFF2F3448)
        val white = Color(0xFFFCFCFD)
        val shadeBlue = Color(0xFFB2C6E0)
        val shadowBlue = Color(0xFFB9D8F5)
        val pink = Color(0xFFF7A6C2)
        val tonguePink = Color(0xFFF99DBE)
        val patch = Color(0xFF3D4256)
        val patchLight = Color(0xFF494E63)

        fun sw(w: Float) = Stroke(width = w * u, cap = StrokeCap.Round, join = StrokeJoin.Round)

        // The walking pose uses the standing body. Clinging uses the sitting body.
        val standingBody = onTimeline || pose == PandaState.WALKING

        if (showShadow) {
            drawOval(
                color = shadowBlue.copy(alpha = 0.85f),
                topLeft = Offset(ox + 22f * u, oy + 88.4f * u),
                size = Size(56f * u, 8.6f * u)
            )
        }

        val blink = forceBlink || (if (t <= 0f) false else ((t + 1.3f) % 4.4f) < 0.13f)
        val eyesClosed = when (pose) {
            PandaState.WAVING, PandaState.WALKING -> false
            else -> blink
        }
        val breath = sin(t * 1.7f)
        val step = sin(cyc * 2f * PI.toFloat())
        val handWave = sin(t * 9f)

        // Pose level transform.
        var scaleX = 1f
        var scaleY = 1f - breath * 0.008f
        var rot = 0f
        var ty = 0f
        when (pose) {
            PandaState.CLINGING -> {
                rot = -8f + sin(t * 1.2f) * 1.2f
            }
            PandaState.WAVING -> {
                rot = -8f + sin(t * 1.2f) * 1.0f
            }
            PandaState.CLIMBING_DOWN -> {
                rot = step * 4f
            }
            PandaState.WALKING -> {
                rot = step * 3f
                ty = -abs(step) * 1.4f
            }
            PandaState.STANDING -> {
                rot = sin(t * 1.2f) * 0.8f
            }
            PandaState.ASKING -> {
                rot = -8f + sin(t * 1.2f) * 1.0f
            }
        }
        if (standingBody) {
            scaleX = 1f
            scaleY = 1f - breath * 0.008f
        }

        // Arm and foot layout. Left is the "outer" side (it touches the screen
        // edge before mirroring). Right arm is the free arm.
        var armLx = 29.6f
        var armLy = 69.2f
        var armLr = 18f
        var armRx = 70.4f
        var armRy = 69.2f
        var armRr = -18f
        var footLx = if (standingBody) 39f else 36f
        var footLy = if (standingBody) 87.2f else 80.2f
        var footLr = 0f
        var footRx = if (standingBody) 61f else 64f
        var footRy = if (standingBody) 87.2f else 80.2f
        var footRr = 0f
        val footScale = if (standingBody) 0.82f else 1f

        when (pose) {
            PandaState.CLINGING -> {
                if (!standingBody) {
                    // Outer arm and outer leg wrap around the bamboo stalk.
                    armLx = 23.6f + sin(t * 1.2f) * 0.3f
                    armLy = 60.8f
                    armLr = 82f + sin(t * 1.2f) * 2.5f
                    armRx = 46.5f
                    armRy = 65.6f
                    armRr = 96f
                    footLx = 28.5f
                    footLy = 78.8f
                    footLr = -34f
                } else {
                    armLx = 27.6f
                    armLr = 6f
                    armRx = 72.4f
                    armRr = -6f
                }
            }
            PandaState.WAVING -> {
                if (!standingBody) {
                    armLx = 23.6f
                    armLy = 60.8f
                    armLr = 82f
                    armRx = 46.5f
                    armRy = 65.6f
                    armRr = 96f
                    footLx = 28.5f
                    footLy = 78.8f
                    footLr = -34f
                }
                // Free arm raised and waving once.
                armRx = 72.4f
                armRy = 57.5f
                armRr = 170f + handWave * 24f
            }
            PandaState.CLIMBING_DOWN -> {
                armLy = 69.2f + step * 3.0f
                armRy = 69.2f - step * 3.0f
                armLr = 18f + step * 12f
                armRr = -18f - step * 12f
                footLy = (if (standingBody) 87.2f else 80.2f) - step * 2.2f
                footRy = (if (standingBody) 87.2f else 80.2f) + step * 2.2f
            }
            PandaState.WALKING -> {
                footLy = 87.2f - max(0f, step) * 2.2f
                footRy = 87.2f - max(0f, -step) * 2.2f
                armLr = 18f + step * 10f
                armRr = -18f - step * 10f
                armLy = 69.2f - step * 0.8f
                armRy = 69.2f + step * 0.8f
            }
            PandaState.STANDING -> {
                if (!standingBody) {
                    // Edge cling when not on the timeline.
                    armLx = 23.6f
                    armLy = 60.8f
                    armLr = 82f
                    armRx = 46.5f
                    armRy = 65.6f
                    armRr = 96f
                    footLx = 28.5f
                    footLy = 78.8f
                    footLr = -34f
                } else {
                    armLx = 27.6f
                    armLr = 6f
                    armRx = 72.4f
                    armRr = -6f
                }
            }
            PandaState.ASKING -> {
                if (!standingBody) {
                    armLx = 23.6f
                    armLy = 60.8f
                    armLr = 82f
                    armRx = 46.5f
                    armRy = 65.6f
                    armRr = 96f
                    footLx = 28.5f
                    footLy = 78.8f
                    footLr = -34f
                }
                // Free arm lifted near the chin, like a question.
                armRx = 71.4f
                armRy = 60.5f
                armRr = 152f + sin(t * 3f) * 4f
            }
        }

        translate(ox, oy) {
            withTransform({
                if (mirror) scale(-1f, 1f, pivot = Offset(50f * u, 50f * u))
                scale(scaleX, scaleY, pivot = Offset(50f * u, 88f * u))
                rotate(rot, pivot = Offset(50f * u, 60f * u))
                translate(0f, ty * u)
            }) {
                // ---- Ears (behind the head) ---------------------------------
                drawCircle(slateDeep, 7.4f * u, Offset(26.2f * u, 31.2f * u))
                drawCircle(outline, 7.4f * u, Offset(26.2f * u, 31.2f * u), style = sw(1.15f))
                drawCircle(slateDeep, 7.4f * u, Offset(73.8f * u, 31.2f * u))
                drawCircle(outline, 7.4f * u, Offset(73.8f * u, 31.2f * u), style = sw(1.15f))
                drawCircle(Color(0xFF232635), 3.6f * u, Offset(26.2f * u, 31.6f * u))
                drawCircle(Color(0xFF232635), 3.6f * u, Offset(73.8f * u, 31.6f * u))

                // ---- Body ---------------------------------------------------
                if (standingBody) {
                    drawOval(slate, Offset(29.5f * u, 55.5f * u), Size(41f * u, 34.5f * u))
                    drawOval(slateLight.copy(alpha = 0.5f), Offset(32f * u, 57.5f * u), Size(12f * u, 9f * u))
                    drawOval(outline, Offset(29.5f * u, 55.5f * u), Size(41f * u, 34.5f * u), style = sw(1.15f))
                } else {
                    drawOval(slate, Offset(28.5f * u, 55.5f * u), Size(43f * u, 32.5f * u))
                    drawOval(slateLight.copy(alpha = 0.55f), Offset(31.5f * u, 57.5f * u), Size(13f * u, 9f * u))
                    drawOval(outline, Offset(28.5f * u, 55.5f * u), Size(43f * u, 32.5f * u), style = sw(1.15f))
                }

                // ---- Belly with jagged fur edge -----------------------------
                // Heart shaped white stomach.
                val belly = Path().apply {
                    moveTo(50f * u, 86f * u)
                    cubicTo(45.5f * u, 82f * u, 34.5f * u, 74f * u, 34.5f * u, 66f * u)
                    cubicTo(34.5f * u, 61f * u, 38.4f * u, 57.6f * u, 42.8f * u, 57.6f * u)
                    cubicTo(46.2f * u, 57.6f * u, 48.8f * u, 59.8f * u, 50f * u, 62.8f * u)
                    cubicTo(51.2f * u, 59.8f * u, 53.8f * u, 57.6f * u, 57.2f * u, 57.6f * u)
                    cubicTo(61.6f * u, 57.6f * u, 65.5f * u, 61f * u, 65.5f * u, 66f * u)
                    cubicTo(65.5f * u, 74f * u, 54.5f * u, 82f * u, 50f * u, 86f * u)
                    close()
                }
                drawPath(belly, white)
                clipPath(belly) {
                    drawOval(shadeBlue, Offset(36f * u, 80.8f * u), Size(28f * u, 8f * u))
                }
                drawPath(belly, outline, style = sw(1.1f))

                // ---- Feet with three pink toe pads --------------------------
                fun drawFoot(cx: Float, cy: Float, deg: Float, sc: Float) {
                    rotate(deg, pivot = Offset(cx * u, cy * u)) {
                        val fw = 14.4f * sc
                        val fh = 16.4f * sc
                        drawOval(slateDark, Offset((cx - fw / 2f) * u, (cy - fh / 2f) * u), Size(fw * u, fh * u))
                        drawOval(outline, Offset((cx - fw / 2f) * u, (cy - fh / 2f) * u), Size(fw * u, fh * u), style = sw(1.15f))
                        val pads = listOf(
                            Triple(-3.3f * sc, -2.6f * sc, 1.35f * sc),
                            Triple(0f, -3.8f * sc, 1.5f * sc),
                            Triple(3.3f * sc, -2.6f * sc, 1.35f * sc)
                        )
                        for ((dx, dy, r) in pads) {
                            drawCircle(pink, r * u, Offset((cx + dx) * u, (cy + dy) * u))
                            drawCircle(outline, r * u, Offset((cx + dx) * u, (cy + dy) * u), style = sw(0.55f))
                        }
                    }
                }
                drawFoot(footLx, footLy, footLr, footScale)
                drawFoot(footRx, footRy, footRr, footScale)

                // ---- Arms ---------------------------------------------------
                fun drawArm(cx: Float, cy: Float, deg: Float) {
                    rotate(deg, pivot = Offset(cx * u, cy * u)) {
                        drawRoundRect(
                            slate,
                            Offset((cx - 4.9f) * u, (cy - 11.2f) * u),
                            Size(9.8f * u, 22.4f * u),
                            CornerRadius(4.9f * u, 4.9f * u)
                        )
                        drawRoundRect(
                            slateLight.copy(alpha = 0.7f),
                            Offset((cx - 3.2f) * u, (cy - 9.4f) * u),
                            Size(3.1f * u, 12f * u),
                            CornerRadius(1.55f * u, 1.55f * u)
                        )
                        drawRoundRect(
                            outline,
                            Offset((cx - 4.9f) * u, (cy - 11.2f) * u),
                            Size(9.8f * u, 22.4f * u),
                            CornerRadius(4.9f * u, 4.9f * u),
                            style = sw(1.15f)
                        )
                    }
                }
                drawArm(armLx, armLy, armLr)
                drawArm(armRx, armRy, armRr)

                // ---- Head ---------------------------------------------------
                val headPath = Path().apply {
                    addOval(Rect(27f * u, 20.5f * u, 73f * u, 66.5f * u))
                }
                drawPath(headPath, white)
                clipPath(headPath) {
                    drawOval(shadeBlue, Offset(25.5f * u, 57.8f * u), Size(49f * u, 14f * u))
                    drawOval(Color(0xFFC5D5EB), Offset(28f * u, 21f * u), Size(44f * u, 11.6f * u))
                    drawOval(Color(0xFFC5D5EB), Offset(22f * u, 34f * u), Size(9f * u, 22f * u))
                    drawOval(Color(0xFFC5D5EB), Offset(69f * u, 34f * u), Size(9f * u, 22f * u))
                }
                drawPath(headPath, outline, style = sw(1.15f))

                // Eyebrows: small white marks above the patches.
                drawArc(
                    Color.White, startAngle = 205f, sweepAngle = 115f, useCenter = false,
                    topLeft = Offset(35.9f * u, 36.6f * u), size = Size(4.8f * u, 2.4f * u),
                    style = sw(1.0f)
                )
                drawArc(
                    Color.White, startAngle = 220f, sweepAngle = 115f, useCenter = false,
                    topLeft = Offset(59.3f * u, 36.6f * u), size = Size(4.8f * u, 2.4f * u),
                    style = sw(1.0f)
                )

                // Tilted eye patches.
                fun drawPatch(cx: Float, deg: Float) {
                    rotate(deg, pivot = Offset(cx * u, 47.2f * u)) {
                        drawOval(patch, Offset((cx - 4.7f) * u, 40f * u), Size(9.4f * u, 14.4f * u))
                        drawOval(patchLight, Offset((cx - 3.1f) * u, 41.6f * u), Size(5.4f * u, 10f * u))
                        drawOval(outline, Offset((cx - 4.7f) * u, 40f * u), Size(9.4f * u, 14.4f * u), style = sw(0.9f))
                    }
                }
                drawPatch(37.6f, -16f)
                drawPatch(62.4f, 16f)

                // Glossy black eyes with white highlights.
                fun drawEye(cx: Float) {
                    val cy = 48.0f
                    if (eyesClosed) {
                        drawArc(
                            outline, startAngle = 15f, sweepAngle = 150f, useCenter = false,
                            topLeft = Offset((cx - 2.2f) * u, (cy - 1.1f) * u),
                            size = Size(4.4f * u, 2.6f * u),
                            style = sw(1.05f)
                        )
                    } else {
                        val ew = 4.0f
                        val eh = 5.6f
                        drawOval(Color(0xFF12131A), Offset((cx - ew / 2f) * u, (cy - eh / 2f) * u), Size(ew * u, eh * u))
                        drawCircle(Color.White, 0.95f * u, Offset((cx - 0.7f) * u, (cy - 1.2f) * u))
                        drawCircle(Color.White.copy(alpha = 0.85f), 0.45f * u, Offset((cx + 0.8f) * u, (cy + 1.3f) * u))
                    }
                }
                drawEye(38.4f)
                drawEye(61.6f)

                // Round glasses on the Now Playing timeline.
                if (glasses) {
                    val gColor = Color(0xFF1F212B)
                    val lensR = 5.0f
                    for (cx in listOf(38.4f, 61.6f)) {
                        drawCircle(Color(0xFFDCEBFA).copy(alpha = 0.22f), lensR * u, Offset(cx * u, 48f * u))
                        drawCircle(gColor, lensR * u, Offset(cx * u, 48f * u), style = sw(1.0f))
                    }
                    drawLine(gColor, Offset(43.4f * u, 47.6f * u), Offset(56.6f * u, 47.6f * u), strokeWidth = 1.0f * u, cap = StrokeCap.Round)
                    drawLine(gColor, Offset(33.4f * u, 47.2f * u), Offset(27.4f * u, 45.6f * u), strokeWidth = 1.0f * u, cap = StrokeCap.Round)
                    drawLine(gColor, Offset(66.6f * u, 47.2f * u), Offset(72.6f * u, 45.6f * u), strokeWidth = 1.0f * u, cap = StrokeCap.Round)
                }

                // Nose.
                drawOval(Color(0xFF23252F), Offset(47.55f * u, 48.2f * u), Size(4.9f * u, 3.3f * u))
                drawCircle(Color.White.copy(alpha = 0.6f), 0.45f * u, Offset(49.1f * u, 49.0f * u))
                drawLine(Color(0xFF23252F), Offset(50f * u, 51.3f * u), Offset(50f * u, 52.5f * u), strokeWidth = 1.0f * u, cap = StrokeCap.Round)

                // Open smile with pink tongue.
                val mouthH = 6.2f
                val mouth = Path().apply {
                    addOval(Rect(45.4f * u, 52.2f * u, 54.6f * u, (52.2f + mouthH) * u))
                }
                drawPath(mouth, Color(0xFF23252F))
                clipPath(mouth) {
                    drawOval(tonguePink, Offset(47.1f * u, 55.3f * u), Size(5.8f * u, 4.4f * u))
                    drawArc(
                        Color(0xFFD97C9A), startAngle = 10f, sweepAngle = 160f, useCenter = false,
                        topLeft = Offset(48.1f * u, 56.2f * u), size = Size(3.8f * u, 2.4f * u),
                        style = sw(0.55f)
                    )
                }
                drawPath(mouth, outline, style = sw(0.85f))
                drawArc(
                    outline, startAngle = 200f, sweepAngle = 110f, useCenter = false,
                    topLeft = Offset(42.6f * u, 51.3f * u), size = Size(4.4f * u, 2.4f * u),
                    style = sw(0.85f)
                )
                drawArc(
                    outline, startAngle = 230f, sweepAngle = 110f, useCenter = false,
                    topLeft = Offset(53f * u, 51.3f * u), size = Size(4.4f * u, 2.4f * u),
                    style = sw(0.85f)
                )

                // ---- Nightcap (always worn, morning and evening) ------------
                run {
                    val hatSwing = when (pose) {
                        PandaState.CLIMBING_DOWN -> step * 7f
                        PandaState.WALKING -> step * 4f
                        PandaState.WAVING -> sin(t * 9f) * 3f
                        else -> sin(t * 1.2f) * 2.5f
                    }
                    val cap = Path().apply {
                        moveTo(27.4f * u, 25.4f * u)
                        cubicTo(27f * u, 18.5f * u, 32.5f * u, 12.5f * u, 39.5f * u, 8.6f * u)
                        cubicTo(44.5f * u, 5.8f * u, 49.5f * u, 4.2f * u, 54.5f * u, 4.4f * u)
                        cubicTo(60.5f * u, 4.6f * u, 65f * u, 7.4f * u, 68.6f * u, 11f * u)
                        cubicTo(71f * u, 13.4f * u, 73.4f * u, 14.8f * u, 76.4f * u, 14.6f * u)
                        cubicTo(79.6f * u, 14.4f * u, 79.8f * u, 18.4f * u, 76.4f * u, 20.4f * u)
                        cubicTo(74.4f * u, 21.6f * u, 71.6f * u, 21f * u, 70.4f * u, 19f * u)
                        cubicTo(71f * u, 22f * u, 72.6f * u, 24f * u, 74.6f * u, 25f * u)
                        lineTo(27.4f * u, 25.4f * u)
                        close()
                    }
                    rotate(hatSwing, pivot = Offset(50f * u, 26f * u)) {
                        drawPath(cap, Color(0xFF585E6E))
                        clipPath(cap) {
                            drawPath(
                                Path().apply {
                                    moveTo(63f * u, 9f * u)
                                    cubicTo(68f * u, 12f * u, 72f * u, 15f * u, 77f * u, 16f * u)
                                    lineTo(77f * u, 23f * u)
                                    lineTo(66f * u, 23f * u)
                                    cubicTo(69f * u, 18f * u, 67f * u, 13f * u, 63f * u, 9f * u)
                                    close()
                                },
                                Color(0xFF484D60)
                            )
                            drawOval(Color(0xFF6E758B), Offset(34f * u, 12f * u), Size(19f * u, 7.5f * u))
                        }
                        drawPath(cap, outline, style = sw(1.15f))
                    }

                    // Wide white folded brim with blue-grey shading.
                    val brim = Path().apply {
                        moveTo(24.8f * u, 25.8f * u)
                        cubicTo(30f * u, 21.8f * u, 42f * u, 20.8f * u, 50f * u, 20.8f * u)
                        cubicTo(59f * u, 20.8f * u, 69f * u, 21.8f * u, 75.2f * u, 25f * u)
                        cubicTo(73.8f * u, 29.2f * u, 63f * u, 32.2f * u, 50f * u, 32.2f * u)
                        cubicTo(37f * u, 32.2f * u, 26.2f * u, 29.2f * u, 24.8f * u, 25.8f * u)
                        close()
                    }
                    drawPath(brim, white)
                    clipPath(brim) {
                        drawOval(Color(0xFFB2C6E0), Offset(25.5f * u, 28.4f * u), Size(49f * u, 6.4f * u))
                        drawOval(Color(0xFFD3DFF0), Offset(28f * u, 22f * u), Size(20f * u, 5f * u))
                    }
                    drawPath(brim, outline, style = sw(1.15f))
                }
            }
        }
    }
}

/**
 * The cat companion, drawn with layered vectors. It shares the same pose
 * states as the panda so every companion can do the same actions in the app.
 */
@Composable
fun CatMascot(
    pose: PandaState,
    modifier: Modifier = Modifier,
    clock: () -> Float = { 0f },
    cycle: () -> Float = { 0f },
    onTimeline: Boolean = false,
    mirror: Boolean = false,
    showShadow: Boolean = false,
    glasses: Boolean = false,
    forceBlink: Boolean = false,
    black: Boolean = false,
) {
    Canvas(modifier.graphicsLayer()) {
        val t = clock()
        val cyc = cycle()
        val u = size.minDimension / 100f
        val ox = (size.width - 100f * u) / 2f
        val oy = (size.height - 100f * u) / 2f

        val orange = if (black) Color(0xFF26262E) else Color(0xFFE8944A)
        val orangeDark = if (black) Color(0xFF14141A) else Color(0xFFB96A2C)
        val cream = if (black) Color.White else Color(0xFFFFF1DA)
        val ink = Color(0xFF2A1B12)
        val line = if (black) Color(0xFFEDEDF2) else ink
        val pink = Color(0xFFF28BA8)
        val amber = if (black) Color(0xFF0B0B10) else Color(0xFF8BD16A)

        fun sw(w: Float) = Stroke(width = w * u, cap = StrokeCap.Round, join = StrokeJoin.Round)

        val standingBody = onTimeline || pose == PandaState.WALKING
        if (showShadow) {
            drawOval(
                color = Color(0xFFB9D8F5).copy(alpha = 0.85f),
                topLeft = Offset(ox + 22f * u, oy + 88f * u),
                size = Size(56f * u, 8.6f * u)
            )
        }

        val blink = forceBlink || (if (t <= 0f) false else ((t + 1.3f) % 4.4f) < 0.13f)
        val eyesClosed = when (pose) {
            PandaState.WAVING, PandaState.WALKING -> false
            else -> blink
        }
        val breath = sin(t * 1.7f)
        val step = sin(cyc * 2f * PI.toFloat())
        var rot = 0f
        var ty = 0f
        when (pose) {
            PandaState.CLINGING -> rot = -6f + sin(t * 1.2f) * 1.2f
            PandaState.WAVING -> rot = -6f + sin(t * 1.2f) * 1.0f
            PandaState.CLIMBING_DOWN -> rot = step * 4f
            PandaState.WALKING -> {
                rot = step * 3f
                ty = -abs(step) * 1.4f
            }
            PandaState.STANDING -> rot = sin(t * 1.2f) * 0.8f
            PandaState.ASKING -> rot = -6f + sin(t * 1.2f) * 1.0f
        }
        val tailSway = sin(t * 2.2f) * 4f

        translate(ox, oy) {
            withTransform({
                if (mirror) scale(-1f, 1f, pivot = Offset(50f * u, 50f * u))
                scale(1f, 1f - breath * 0.008f, pivot = Offset(50f * u, 88f * u))
                rotate(rot, pivot = Offset(50f * u, 62f * u))
                translate(0f, ty * u)
            }) {
                // Tail.
                val tail = Path().apply {
                    moveTo(69f * u, 72f * u)
                    quadraticBezierTo(92f * u, (64f + tailSway) * u, 86f * u, (42f + tailSway) * u)
                }
                drawPath(tail, orangeDark, style = sw(7f))
                drawCircle(orange, 4.2f * u, Offset(86f * u, (41f + tailSway) * u))

                // Feet.
                val footOff = if (pose == PandaState.WALKING) step * 4f else 0f
                drawOval(orange, Offset((33f + footOff) * u, 81f * u), Size(15f * u, 9f * u))
                drawOval(orange, Offset((52f - footOff) * u, 81f * u), Size(15f * u, 9f * u))
                drawOval(cream, Offset((37f + footOff) * u, 84f * u), Size(7f * u, 4f * u))
                drawOval(cream, Offset((56f - footOff) * u, 84f * u), Size(7f * u, 4f * u))

                // Body and heart shaped stomach.
                drawOval(orange, Offset(29f * u, 49f * u), Size(42f * u, 39f * u))
                val heart = Path().apply {
                    moveTo(50f * u, 83f * u)
                    cubicTo(46.4f * u, 79.4f * u, 37.4f * u, 73f * u, 37.4f * u, 66.4f * u)
                    cubicTo(37.4f * u, 62f * u, 40.7f * u, 58.8f * u, 44.3f * u, 58.8f * u)
                    cubicTo(47.1f * u, 58.8f * u, 49.3f * u, 60.6f * u, 50f * u, 63f * u)
                    cubicTo(50.7f * u, 60.6f * u, 52.9f * u, 58.8f * u, 55.7f * u, 58.8f * u)
                    cubicTo(59.3f * u, 58.8f * u, 62.6f * u, 62f * u, 62.6f * u, 66.4f * u)
                    cubicTo(62.6f * u, 73f * u, 53.6f * u, 79.4f * u, 50f * u, 83f * u)
                    close()
                }
                drawPath(heart, cream)

                // Arms. Raise them when waving.
                val lift = if (pose == PandaState.WAVING) 13f + sin(t * 9f) * 4f else 0f
                drawLine(
                    color = orange,
                    start = Offset(33f * u, 63f * u),
                    end = Offset((24f - lift * 0.3f) * u, (68f - lift) * u),
                    strokeWidth = 7f * u,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = orange,
                    start = Offset(67f * u, 63f * u),
                    end = Offset((76f + lift * 0.3f) * u, (68f - lift) * u),
                    strokeWidth = 7f * u,
                    cap = StrokeCap.Round
                )

                // Ears (behind head).
                val leftEar = Path().apply {
                    moveTo(28f * u, 28f * u)
                    lineTo(32f * u, 9f * u)
                    lineTo(45f * u, 22f * u)
                    close()
                }
                val rightEar = Path().apply {
                    moveTo(72f * u, 28f * u)
                    lineTo(68f * u, 9f * u)
                    lineTo(55f * u, 22f * u)
                    close()
                }
                drawPath(leftEar, orange)
                drawPath(rightEar, orange)
                drawLine(orangeDark, Offset(31f * u, 24f * u), Offset(33f * u, 14f * u), 2.2f * u, StrokeCap.Round)
                drawLine(orangeDark, Offset(69f * u, 24f * u), Offset(67f * u, 14f * u), 2.2f * u, StrokeCap.Round)
                drawPath(
                    Path().apply {
                        moveTo(31f * u, 24f * u); lineTo(33f * u, 15f * u); lineTo(41f * u, 22f * u); close()
                    },
                    pink
                )
                drawPath(
                    Path().apply {
                        moveTo(69f * u, 24f * u); lineTo(67f * u, 15f * u); lineTo(59f * u, 22f * u); close()
                    },
                    pink
                )

                // Head.
                drawCircle(orange, 22f * u, Offset(50f * u, 38f * u))
                // Head stripes.
                drawLine(orangeDark, Offset(44f * u, 18f * u), Offset(42f * u, 25f * u), 2.4f * u, StrokeCap.Round)
                drawLine(orangeDark, Offset(50f * u, 17f * u), Offset(50f * u, 25f * u), 2.4f * u, StrokeCap.Round)
                drawLine(orangeDark, Offset(56f * u, 18f * u), Offset(58f * u, 25f * u), 2.4f * u, StrokeCap.Round)

                // Eyes.
                val leftEye = Offset(39f * u, 38f * u)
                val rightEye = Offset(61f * u, 38f * u)
                if (eyesClosed) {
                    drawLine(line, Offset(35f * u, 38f * u), Offset(43f * u, 38f * u), 2.2f * u, StrokeCap.Round)
                    drawLine(line, Offset(57f * u, 38f * u), Offset(65f * u, 38f * u), 2.2f * u, StrokeCap.Round)
                } else if (black) {
                    // Black cat: white eyes with big black pupils.
                    drawOval(Color.White, Offset(34.5f * u, 32.5f * u), Size(9.5f * u, 11f * u))
                    drawOval(Color.White, Offset(56.5f * u, 32.5f * u), Size(9.5f * u, 11f * u))
                    drawOval(amber, Offset(37f * u, 34f * u), Size(5.2f * u, 8f * u))
                    drawOval(amber, Offset(58.2f * u, 34f * u), Size(5.2f * u, 8f * u))
                    drawCircle(Color.White, 1.0f * u, Offset(38.6f * u, 35.8f * u))
                    drawCircle(Color.White, 1.0f * u, Offset(59.8f * u, 35.8f * u))
                } else {
                    drawOval(amber, Offset(34.5f * u, 33f * u), Size(9f * u, 10f * u))
                    drawOval(amber, Offset(56.5f * u, 33f * u), Size(9f * u, 10f * u))
                    drawOval(ink, Offset(38f * u, 35f * u), Size(3.4f * u, 7f * u))
                    drawOval(ink, Offset(59f * u, 35f * u), Size(3.4f * u, 7f * u))
                    drawCircle(Color.White, 1.1f * u, Offset(39f * u, 36.5f * u))
                    drawCircle(Color.White, 1.1f * u, Offset(60f * u, 36.5f * u))
                }

                // Nose and mouth.
                drawPath(
                    Path().apply {
                        moveTo(47f * u, 46f * u); lineTo(53f * u, 46f * u); lineTo(50f * u, 49f * u); close()
                    },
                    pink
                )
                drawArc(line, 15f, 150f, false, Offset(45f * u, 47f * u), Size(5f * u, 5f * u), style = sw(1.3f))
                drawArc(line, 15f, 150f, false, Offset(50f * u, 47f * u), Size(5f * u, 5f * u), style = sw(1.3f))

                // Whiskers.
                drawLine(line, Offset(29f * u, 45f * u), Offset(19f * u, 43f * u), 1.2f * u, StrokeCap.Round)
                drawLine(line, Offset(29f * u, 48f * u), Offset(19f * u, 50f * u), 1.2f * u, StrokeCap.Round)
                drawLine(line, Offset(71f * u, 45f * u), Offset(81f * u, 43f * u), 1.2f * u, StrokeCap.Round)
                drawLine(line, Offset(71f * u, 48f * u), Offset(81f * u, 50f * u), 1.2f * u, StrokeCap.Round)

                // Cheeks.
                drawCircle(pink.copy(alpha = 0.45f), 3.2f * u, Offset(33f * u, 45f * u))
                drawCircle(pink.copy(alpha = 0.45f), 3.2f * u, Offset(67f * u, 45f * u))

                if (glasses) {
                    drawCircle(line, 9.5f * u, leftEye, style = sw(2.2f))
                    drawCircle(line, 9.5f * u, rightEye, style = sw(2.2f))
                    drawLine(line, Offset(48f * u, 37f * u), Offset(52f * u, 37f * u), 2f * u, StrokeCap.Round)
                }
            }
        }
    }
}

@Composable
fun DancingCompanion(playing: Boolean, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "companionDance")
    val beat = if (playing) 460 else 2000
    val bounce by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(beat, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "bounce"
    )
    val sway by transition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(beat * 2, easing = FastOutSlowInEasing),
            RepeatMode.Reverse
        ),
        label = "sway"
    )
    val wave by transition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(beat, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "wave"
    )
    val note by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(if (playing) 1400 else 3200, easing = LinearEasing),
            RepeatMode.Restart
        ),
        label = "note"
    )

    val bodyColor = MaterialTheme.colorScheme.primary
    val mouthColor = MaterialTheme.colorScheme.onPrimary
    val noteColor = MaterialTheme.colorScheme.primary
    val amplitude = if (playing) 1f else 0.25f

    Canvas(modifier.graphicsLayer()) {
        val w = size.width
        val h = size.height
        val cx = w * 0.5f
        val bob = bounce * h * 0.055f * amplitude
        val cy = h * 0.50f - bob
        val bodyW = w * 0.54f
        val bodyH = h * 0.52f
        val tilt = sway * 7f * amplitude

        // Soft shadow on the floor.
        drawOval(
            color = Color.Black.copy(alpha = 0.22f),
            topLeft = Offset(cx - bodyW * 0.42f, h * 0.87f),
            size = Size(bodyW * 0.84f, h * 0.07f)
        )

        // Feet.
        val footW = bodyW * 0.22f
        val footH = h * 0.10f
        drawOval(
            color = bodyColor,
            topLeft = Offset(cx - bodyW * 0.30f, h * 0.77f - bob * 0.4f),
            size = Size(footW, footH)
        )
        drawOval(
            color = bodyColor,
            topLeft = Offset(cx + bodyW * 0.08f, h * 0.77f - bob * 0.4f),
            size = Size(footW, footH)
        )

        rotate(degrees = tilt, pivot = Offset(cx, cy + bodyH * 0.5f)) {
            // Waving arms.
            val armSwing = wave * 0.34f * amplitude
            val armWidth = bodyW * 0.11f
            drawLine(
                color = bodyColor,
                start = Offset(cx - bodyW * 0.44f, cy + bodyH * 0.02f),
                end = Offset(cx - bodyW * 0.82f, cy - bodyH * (0.16f + armSwing)),
                strokeWidth = armWidth,
                cap = StrokeCap.Round
            )
            drawLine(
                color = bodyColor,
                start = Offset(cx + bodyW * 0.44f, cy + bodyH * 0.02f),
                end = Offset(cx + bodyW * 0.82f, cy - bodyH * (0.16f - armSwing)),
                strokeWidth = armWidth,
                cap = StrokeCap.Round
            )

            // Body.
            drawRoundRect(
                color = bodyColor,
                topLeft = Offset(cx - bodyW * 0.5f, cy - bodyH * 0.5f),
                size = Size(bodyW, bodyH),
                cornerRadius = CornerRadius(bodyW * 0.38f, bodyW * 0.38f)
            )

            // Eyes.
            val eyeR = bodyW * 0.13f
            val eyeY = cy - bodyH * 0.12f
            val leftEyeX = cx - bodyW * 0.19f
            val rightEyeX = cx + bodyW * 0.19f
            drawCircle(Color.White, eyeR, Offset(leftEyeX, eyeY))
            drawCircle(Color.White, eyeR, Offset(rightEyeX, eyeY))
            val pupilShift = sway * eyeR * 0.25f
            val pupilR = eyeR * 0.52f
            val pupilColor = Color(0xFF1A1A1E)
            drawCircle(pupilColor, pupilR, Offset(leftEyeX + pupilShift, eyeY + eyeR * 0.12f))
            drawCircle(pupilColor, pupilR, Offset(rightEyeX + pupilShift, eyeY + eyeR * 0.12f))

            // Smile.
            val mouthW = bodyW * 0.36f
            val mouthH = bodyH * 0.24f
            drawArc(
                color = mouthColor,
                startAngle = 20f,
                sweepAngle = 140f,
                useCenter = false,
                topLeft = Offset(cx - mouthW * 0.5f, cy + bodyH * 0.02f),
                size = Size(mouthW, mouthH),
                style = Stroke(width = bodyW * 0.055f, cap = StrokeCap.Round)
            )

            // Cheeks.
            val cheekAlpha = 0.28f * (0.6f + 0.4f * amplitude)
            drawCircle(
                Color.White.copy(alpha = cheekAlpha),
                bodyW * 0.07f,
                Offset(cx - bodyW * 0.35f, cy + bodyH * 0.10f)
            )
            drawCircle(
                Color.White.copy(alpha = cheekAlpha),
                bodyW * 0.07f,
                Offset(cx + bodyW * 0.35f, cy + bodyH * 0.10f)
            )
        }

        // A little note floats up while music plays.
        if (playing) {
            val r = w * 0.042f
            val nx = cx + bodyW * (0.62f + 0.10f * note)
            val ny = cy - bodyH * (0.22f + 0.85f * note)
            val alpha = (1f - note).coerceIn(0f, 1f) * 0.9f
            val c = noteColor.copy(alpha = alpha)
            drawOval(
                color = c,
                topLeft = Offset(nx - r, ny - r * 0.6f),
                size = Size(r * 1.7f, r * 1.25f)
            )
            drawLine(
                color = c,
                start = Offset(nx + r * 0.55f, ny - r * 0.5f),
                end = Offset(nx + r * 0.55f, ny - r * 3.0f),
                strokeWidth = r * 0.3f,
                cap = StrokeCap.Round
            )
            drawLine(
                color = c,
                start = Offset(nx + r * 0.55f, ny - r * 3.0f),
                end = Offset(nx + r * 1.5f, ny - r * 2.2f),
                strokeWidth = r * 0.3f,
                cap = StrokeCap.Round
            )
        }
    }
}


@Preview(showBackground = true, backgroundColor = 0xFF0E0E10)
@Composable
private fun PandaMascotPreview() {
    androidx.compose.material3.MaterialTheme {
        PandaMascot(pose = PandaState.CLINGING, modifier = Modifier.size(120.dp), clock = { 1.5f })
    }
}
