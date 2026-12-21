package com.ytmrs.android.lyrics

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ytmrs.android.playback.PlaybackManager
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.math.sin

/** One word (or word group) on screen, with its own timing. */
data class LyricToken(
    val text: String,
    val startMs: Long,
    val durMs: Long,
    val bg: Boolean = false,
    val lineSynced: Boolean = false
)

object LyricTokens {
    /** Splits the line's timed parts into word tokens; time is pro-rated by characters. */
    fun words(parts: List<LyricPart>, bg: Boolean): List<LyricToken> {
        val out = mutableListOf<LyricToken>()
        val current = StringBuilder()
        var curStart = 0L
        var curEnd = 0L
        var open = false

        fun flush() {
            if (open && current.isNotEmpty()) {
                out.add(LyricToken(current.toString(), curStart, (curEnd - curStart).coerceAtLeast(0L), bg))
            }
            current.setLength(0)
            open = false
        }

        for (part in parts.filter { it.bg == bg }) {
            val text = part.text
            if (text.isEmpty()) continue
            val anyTimed = parts.any { !it.bg && it.durMs > 0 }
            if (!anyTimed || part.durMs <= 0) {
                // Untimed part: append words at the line's start.
                var i = 0
                while (i < text.length) {
                    val ws = text[i].isWhitespace()
                    var j = i
                    while (j < text.length && text[j].isWhitespace() == ws) j++
                    val chunk = text.substring(i, j)
                    if (ws) flush()
                    else {
                        if (!open) {
                            curStart = part.startMs
                            curEnd = part.startMs
                            open = true
                        }
                        current.append(chunk)
                    }
                    i = j
                }
                continue
            }
            val total = text.count { !it.isWhitespace() }.coerceAtLeast(1)
            var cursor = 0
            var i = 0
            while (i < text.length) {
                val ws = text[i].isWhitespace()
                var j = i
                while (j < text.length && text[j].isWhitespace() == ws) j++
                val chunk = text.substring(i, j)
                if (ws) {
                    flush()
                } else {
                    val n = chunk.length
                    val start = part.startMs + (part.durMs.toDouble() * cursor / total).roundToLong()
                    val end = part.startMs + (part.durMs.toDouble() * (cursor + n) / total).roundToLong()
                    cursor += n
                    if (!open) {
                        curStart = start
                        curEnd = end
                        open = true
                    } else {
                        if (end > curEnd) curEnd = end
                    }
                    current.append(chunk)
                }
                i = j
            }
            // Keep the current word open across parts that have no trailing space.
            if (part.text.isNotEmpty() && part.text.last().isWhitespace()) flush()
        }
        flush()
        return out
    }

    /** Main words and background vocals of one line. */
    fun of(line: LyricLine): Pair<List<LyricToken>, List<LyricToken>> {
        val main = if (line.hasWordTiming) {
            words(line.parts, bg = false).ifEmpty { lineSyncedWords(line) }
        } else {
            lineSyncedWords(line)
        }
        val bg = if (line.parts.any { it.bg }) words(line.parts, bg = true) else emptyList()
        return main to bg
    }

    /**
     * A line without word timing becomes words fading in 50 ms after each other,
     * as ytm-rs `buildLineSyncedParts` does.
     */
    private fun lineSyncedWords(line: LyricLine): List<LyricToken> {
        val words = line.text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        return words.mapIndexed { i, w ->
            LyricToken(w, line.timeMs + i * 50L, 0L, bg = false, lineSynced = true)
        }
    }
}

/**
 * The lyrics clock: the audio position smoothed so it never steps backwards
 * while playing, shown 150 ms ahead for word-timed lyrics and 115 ms for
 * line-timed lyrics (port of ytm-rs `Clock` and the karaoke timing offsets).
 * [userOffsetMs] is added on top: positive values show lyrics later.
 */
@Composable
fun rememberLyricsTime(
    playback: PlaybackManager,
    rich: Boolean,
    userOffsetMs: Int
): State<Long> {
    val state = playback.state
    val playing = state.playing
    val trackId = state.current?.id
    val lead = if (rich) 150L else 115L
    val shown = remember { mutableLongStateOf(state.positionMs) }
    val offset = remember { derivedStateOf { lead - userOffsetMs } }

    LaunchedEffect(playing, trackId) {
        if (!playing) {
            shown.longValue = playback.state.positionMs
            return@LaunchedEffect
        }
        var lastNanos = withFrameNanos { it }
        var lastShown = shown.longValue.toDouble()
        while (true) {
            withFrameNanos { now ->
                val target = playback.state.positionMs
                val dt = ((now - lastNanos).coerceIn(0L, 120_000_000L)) / 1_000_000_000.0
                lastNanos = now
                if (target <= 0L) {
                    shown.longValue = target
                    lastShown = target.toDouble()
                    return@withFrameNanos
                }
                val predicted = lastShown + dt * 1000.0
                val err = target - predicted
                val next = if (abs(err) > 250.0) {
                    target.toDouble()
                } else {
                    maxOf(predicted + err * minOf(dt * 6.0, 1.0), lastShown)
                }
                shown.longValue = next.toLong()
                lastShown = next
            }
        }
    }

    val out = remember(offset) {
        derivedStateOf { shown.longValue + offset.value }
    }
    return out
}

/**
 * Draws one line with karaoke reveal: every word has a dim copy and a lit copy
 * clipped by the word's progress. Lines without word timing fade their words in
 * one by one.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KaraokeLine(
    line: LyricLine,
    timeMs: Long,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    litColor: Color,
    dimColor: Color,
    modifier: Modifier = Modifier,
    alignCenter: Boolean = true,
    fontWeight: FontWeight = FontWeight.SemiBold,
    showBackground: Boolean = true
) {
    val tokens = remember(line) { LyricTokens.of(line) }
    val wordGap: Dp = (fontSize.value * 0.28f).dp
    val chipAlignment = if (alignCenter) Alignment.CenterHorizontally else Alignment.Start

    Column(modifier = modifier, horizontalAlignment = if (alignCenter) Alignment.CenterHorizontally else Alignment.Start) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(wordGap, alignment = chipAlignment),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            for (token in tokens.first) {
                KaraokeWord(token, timeMs, fontSize, lineHeight, litColor, dimColor, fontWeight)
            }
        }
        if (showBackground && tokens.second.isNotEmpty()) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(wordGap, alignment = chipAlignment)
            ) {
                val bgSize = fontSize * 0.78f
                for (token in tokens.second) {
                    KaraokeWord(
                        token, timeMs, bgSize, bgSize * 1.3f,
                        litColor.copy(alpha = 0.7f), dimColor.copy(alpha = 0.55f),
                        FontWeight.Medium, italic = true
                    )
                }
            }
        }
    }
}

@Composable
private fun KaraokeWord(
    token: LyricToken,
    timeMs: Long,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    litColor: Color,
    dimColor: Color,
    fontWeight: FontWeight,
    italic: Boolean = false
) {
    val fraction = when {
        token.lineSynced -> ((timeMs - token.startMs) / 220f).coerceIn(0f, 1f)
        token.durMs > 0 -> ((timeMs - token.startMs) / token.durMs.toFloat()).coerceIn(0f, 1f)
        else -> if (timeMs >= token.startMs) 1f else 0f
    }
    val pop = if (!token.lineSynced && fraction > 0f && fraction < 1f) {
        1f + 0.045f * sin(PI * fraction).toFloat()
    } else 1f
    val clipFraction = if (token.lineSynced) 1f else fraction
    Box(
        modifier = Modifier.graphicsLayer {
            scaleX = pop
            scaleY = pop
            translationY = if (!token.lineSynced && fraction > 0f && fraction < 1f) -6f else 0f
        }
    ) {
        Text(
            text = token.text,
            color = dimColor,
            fontSize = fontSize,
            lineHeight = lineHeight,
            fontWeight = fontWeight,
            fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal
        )
        if (fraction > 0f) {
            Text(
                text = token.text,
                color = litColor,
                fontSize = fontSize,
                lineHeight = lineHeight,
                fontWeight = fontWeight,
                fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
                modifier = Modifier
                    .graphicsLayer {
                        alpha = if (token.lineSynced) fraction else 1f
                        translationY = if (token.lineSynced) (1f - fraction) * 6f * density else 0f
                    }
                    .drawWithContent {
                        if (clipFraction >= 1f) {
                            drawContent()
                        } else {
                            val scope = this
                            clipRect(right = size.width * clipFraction) { scope.drawContent() }
                        }
                    }
            )
        }
    }
}

/**
 * Full-screen synced lyrics: karaoke lines that follow the smooth clock, with
 * the active line kept in view and the next line scrolled in 0.5 s early.
 */
@Composable
fun SmoothLyricsList(
    playback: PlaybackManager,
    lines: List<LyricLine>,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(top = 190.dp, bottom = 170.dp),
    fontSize: TextUnit = 25.sp
) {
    val userOffset by LyricsCoordinator.offsetMs.collectAsState()
    val rich = remember(lines) { lines.any { it.hasWordTiming } }
    val time = rememberLyricsTime(playback, rich, userOffset)
    val active by remember(lines) {
        derivedStateOf { LrcParser.findActiveLineIndex(lines, time.value) }
    }
    val scrollIndex by remember(lines) {
        derivedStateOf {
            if (lines.isEmpty()) 0
            else LrcParser.findActiveLineIndex(lines, time.value + 500L).coerceIn(0, lines.lastIndex)
        }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(scrollIndex, lines.size) {
        if (lines.isNotEmpty()) {
            listState.animateScrollToItem(scrollIndex)
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        state = listState,
        contentPadding = contentPadding
    ) {
        itemsIndexed(
            items = lines,
            key = { i, line -> "$i-${line.timeMs}-${line.text.hashCode()}" }
        ) { i, line ->
            val isActive = i == active
            val distance = if (active < 0) 2 else abs(i - active)
            val alpha by animateFloatAsState(
                targetValue = when {
                    isActive -> 1f
                    distance == 1 -> 0.62f
                    else -> 0.4f
                },
                animationSpec = tween(300),
                label = "lineAlpha"
            )
            val lit by animateColorAsState(
                targetValue = if (isActive) Color.White else Color.White.copy(alpha = 0.92f),
                animationSpec = tween(300),
                label = "lineLit"
            )
            val dim by animateColorAsState(
                targetValue = Color.White.copy(alpha = if (isActive) 0.42f else 0.55f),
                animationSpec = tween(300),
                label = "lineDim"
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSeek(line.timeMs) }
                    .graphicsLayer {
                        this.alpha = if (active < 0) 0.75f else alpha
                    }
                    .padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                KaraokeLine(
                    line = line,
                    timeMs = time.value,
                    fontSize = fontSize,
                    lineHeight = (fontSize.value * 1.32f).sp,
                    litColor = lit,
                    dimColor = dim,
                    fontWeight = FontWeight.SemiBold
                )
                val roman = line.romanization
                val romanAlpha by animateFloatAsState(
                    targetValue = if (isActive) 0.75f else 0.45f,
                    animationSpec = tween(300),
                    label = "lineRoman"
                )
                if (!roman.isNullOrBlank()) {
                    Text(
                        text = roman,
                        color = Color.White.copy(alpha = romanAlpha),
                        fontSize = 15.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                val translation = line.translation
                val trAlpha by animateFloatAsState(
                    targetValue = if (isActive) 1f else 0.55f,
                    animationSpec = tween(300),
                    label = "lineTranslation"
                )
                if (!translation.isNullOrBlank() && !translation.equals(line.text, ignoreCase = true)) {
                    Text(
                        text = translation,
                        color = Color(0xFFFFD9A0).copy(alpha = trAlpha),
                        fontSize = 15.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        }
    }
}

/**
 * The compact lyric line in Now Playing: karaoke words for the active line,
 * fading to the next line, then its translation.
 */
@Composable
fun NowPlayingSmoothLine(
    playback: PlaybackManager,
    lines: List<LyricLine>,
    litColor: Color,
    dimColor: Color,
    modifier: Modifier = Modifier
) {
    val userOffset by LyricsCoordinator.offsetMs.collectAsState()
    val rich = remember(lines) { lines.any { it.hasWordTiming } }
    val time = rememberLyricsTime(playback, rich, userOffset)
    val active by remember(lines) {
        derivedStateOf {
            val idx = LrcParser.findActiveLineIndex(lines, time.value)
            if (idx >= 0) lines.getOrNull(idx) else null
        }
    }
    val fallback = lines.firstOrNull()
    AnimatedContent(
        targetState = active,
        transitionSpec = {
            (fadeIn(tween(220)) + slideInVertically(tween(260)) { it / 6 }) togetherWith
                (fadeOut(tween(160)) + slideOutVertically(tween(200)) { -it / 8 })
        },
        contentKey = { it?.let { l -> "${l.timeMs}-${l.text}" } },
        label = "nowPlayingLine",
        modifier = modifier
    ) { line ->
        if (line == null) {
            Text(
                text = fallback?.text ?: "",
                color = dimColor,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            Column(Modifier.fillMaxWidth()) {
                KaraokeLine(
                    line = line,
                    timeMs = time.value,
                    fontSize = 18.sp,
                    lineHeight = 24.sp,
                    litColor = litColor,
                    dimColor = dimColor,
                    alignCenter = false,
                    fontWeight = FontWeight.SemiBold,
                    showBackground = false
                )
                val translation = line.translation
                if (!translation.isNullOrBlank() && !translation.equals(line.text, ignoreCase = true)) {
                    Text(
                        text = translation,
                        color = litColor.copy(alpha = 0.82f),
                        fontSize = 14.sp,
                        modifier = Modifier.padding(top = 3.dp)
                    )
                }
            }
        }
    }
}
