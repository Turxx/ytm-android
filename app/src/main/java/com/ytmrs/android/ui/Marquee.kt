package com.ytmrs.android.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ytmrs.core.Link
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * One line that scrolls like a marquee only when its content is wider than the
 * box. It pauses 2 seconds at the start, scrolls at about 30dp/s with a gap and
 * repeats. Fades both edges while scrolling.
 */
@Composable
private fun MarqueeRow(
    contentKey: Any?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val density = LocalDensity.current
    val gapPx = with(density) { 40.dp.toPx() }
    val speedPxPerSec = with(density) { 30.dp.toPx() }
    var containerWidth by remember { mutableIntStateOf(0) }
    var contentWidth by remember { mutableIntStateOf(0) }
    val shouldScroll = containerWidth > 0 && contentWidth > containerWidth + 4
    val offset = remember { Animatable(0f) }

    LaunchedEffect(contentKey, shouldScroll, contentWidth, containerWidth) {
        offset.snapTo(0f)
        if (!shouldScroll) return@LaunchedEffect
        val total = contentWidth + gapPx
        val durationMs = ((total / speedPxPerSec) * 1000f).roundToInt().coerceAtLeast(600)
        while (true) {
            delay(2000)
            offset.animateTo(total, tween(durationMillis = durationMs, easing = LinearEasing))
            offset.snapTo(0f)
        }
    }

    Layout(
        modifier = modifier
            .fillMaxWidth()
            .clipToBounds()
            .then(if (shouldScroll) Modifier.softFadeEdges() else Modifier)
            .onGloballyPositioned { containerWidth = it.size.width },
        content = {
            Row(
                modifier = Modifier
                    .onGloballyPositioned { contentWidth = it.size.width }
                    .graphicsLayer { translationX = -offset.value },
                verticalAlignment = Alignment.CenterVertically
            ) { content() }
            if (shouldScroll) {
                Row(
                    modifier = Modifier.clearAndSetSemantics { },
                    verticalAlignment = Alignment.CenterVertically
                ) { content() }
            }
        }
    ) { measurables, constraints ->
        val unbounded = constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity)
        val placeables = measurables.map { it.measure(unbounded) }
        val width = if (constraints.maxWidth == Constraints.Infinity) {
            placeables.firstOrNull()?.width ?: 0
        } else constraints.maxWidth
        val height = placeables.maxOfOrNull { it.height } ?: 0
        layout(width, height) {
            val cw = placeables.firstOrNull()?.width ?: 0
            val dx = -(offset.value).roundToInt()
            placeables.getOrNull(0)?.placeRelative(dx, 0)
            placeables.getOrNull(1)?.placeRelative(dx + cw + gapPx.roundToInt(), 0)
        }
    }
}

private fun Modifier.softFadeEdges(fade: Dp = 24.dp): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val f = fade.toPx().coerceAtMost(size.width / 3f)
        if (f <= 0f || size.width <= 0f) return@drawWithContent
        val frac = (f / size.width).coerceIn(0f, 0.5f)
        drawRect(
            brush = Brush.horizontalGradient(
                0f to Color.Transparent,
                frac to Color.Black,
                (1f - frac) to Color.Black,
                1f to Color.Transparent
            ),
            blendMode = BlendMode.DstIn
        )
    }

/** Long text on one line with marquee scrolling. */
@Composable
fun MarqueeText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.White,
    fontSize: TextUnit = 22.sp,
    fontWeight: FontWeight = FontWeight.Bold,
    shadow: Shadow? = null
) {
    MarqueeRow(contentKey = text, modifier = modifier) {
        Text(
            text = text,
            color = color,
            fontSize = fontSize,
            fontWeight = fontWeight,
            maxLines = 1,
            softWrap = false,
            style = TextStyle(shadow = shadow)
        )
    }
}

/**
 * All artist names on one line, comma separated. Each name with an id opens
 * that artist page. Scrolls as a marquee when the line is too wide.
 */
@Composable
fun MarqueeArtists(
    artists: List<Link>,
    onOpenArtist: (String) -> Unit,
    modifier: Modifier = Modifier,
    color: Color = Color.White.copy(alpha = 0.78f),
    fontSize: TextUnit = 15.sp,
    fontWeight: FontWeight = FontWeight.Normal,
    shadow: Shadow? = null,
    clickable: Boolean = true
) {
    if (artists.isEmpty()) return
    val key = artists.joinToString("|") { "${it.id}:${it.name}" }
    MarqueeRow(contentKey = key, modifier = modifier) {
        artists.forEachIndexed { index, artist ->
            val id = artist.id
            val base = Modifier.padding(horizontal = 1.dp)
            val mod = if (clickable && !id.isNullOrBlank()) {
                Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClickLabel = "Open artist ${artist.name}") { onOpenArtist(id) }
                    .semantics { contentDescription = "Open artist ${artist.name}" }
                    .padding(horizontal = 2.dp)
            } else {
                Modifier.padding(horizontal = 1.dp)
            }
            Text(
                text = artist.name,
                color = color,
                fontSize = fontSize,
                fontWeight = fontWeight,
                maxLines = 1,
                softWrap = false,
                style = TextStyle(shadow = shadow),
                modifier = mod
            )
            if (index < artists.lastIndex) {
                Text(
                    text = ", ",
                    color = color,
                    fontSize = fontSize,
                    maxLines = 1,
                    softWrap = false,
                    style = TextStyle(shadow = shadow),
                    modifier = base
                )
            }
        }
    }
}
