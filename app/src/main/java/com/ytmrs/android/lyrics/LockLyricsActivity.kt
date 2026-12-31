package com.ytmrs.android.lyrics

import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ytmrs.android.playback.PlaybackManager
import com.ytmrs.android.ui.LyricsBackdropBackground
import com.ytmrs.android.ui.PlayerGestureIndicator
import com.ytmrs.android.ui.PlayerGestureIndicatorBadge
import com.ytmrs.android.ui.YtmTheme
import com.ytmrs.android.ui.currentMediaVolumeFraction
import com.ytmrs.android.ui.currentScreenBrightness
import com.ytmrs.android.ui.findActivity
import com.ytmrs.android.ui.formatMs
import com.ytmrs.android.ui.restoreScreenBrightness
import com.ytmrs.android.ui.setMediaVolumeFraction
import com.ytmrs.android.ui.setScreenBrightness
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Full-screen lyrics for the lock screen. Shows karaoke lyrics that follow
 * playback, with translation and romanization. Tap a line to seek. When
 * opened from the lock screen and the song has no lyrics, the screen closes
 * so the user's normal lock screen shows.
 */
class LockLyricsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val fromLock = intent.getBooleanExtra(EXTRA_FROM_LOCK, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val playback = PlaybackManager.get(applicationContext)
        LyricsCoordinator.attach(applicationContext, playback)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        setContent {
            YtmTheme {
                LockLyricsScreen(
                    playback = playback,
                    fromLock = fromLock,
                    onClose = { finish() }
                )
            }
        }
    }

    companion object {
        const val EXTRA_FROM_LOCK = "from_lock"

        fun start(context: Context, fromLock: Boolean = false) {
            val intent = Intent(context, LockLyricsActivity::class.java).apply {
                if (fromLock) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(EXTRA_FROM_LOCK, fromLock)
            }
            context.startActivity(intent)
        }
    }
}

private enum class LyricsUiState { EMPTY, LOADING, SYNCED, PLAIN, NOT_FOUND }

@Composable
private fun LockLyricsScreen(playback: PlaybackManager, fromLock: Boolean, onClose: () -> Unit) {
    val state = playback.state
    val track = state.current
    val status by LyricsCoordinator.status.collectAsState()
    val lines by LyricsCoordinator.lines.collectAsState()
    val plain by LyricsCoordinator.plain.collectAsState()
    val sources by LyricsCoordinator.sources.collectAsState()
    val selected by LyricsCoordinator.selectedSource.collectAsState()
    val translating by LyricsCoordinator.translating.collectAsState()
    val fullBackground by LyricsCoordinator.fullBackground.collectAsState()
    val lockBackground by LyricsCoordinator.lockBackground.collectAsState()
    var showSources by remember { mutableStateOf(false) }
    val backdrop = if (fromLock) lockBackground else fullBackground
    val context = LocalContext.current
    val window = context.findActivity()?.window
    val scope = rememberCoroutineScope()
    val originalBrightness = remember {
        window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    }
    DisposableEffect(window) {
        onDispose { restoreScreenBrightness(window, originalBrightness) }
    }
    var indicator by remember { mutableStateOf<PlayerGestureIndicator?>(null) }
    var indicatorJob by remember { mutableStateOf<Job?>(null) }
    fun showIndicator(next: PlayerGestureIndicator) {
        indicator = next
        indicatorJob?.cancel()
        indicatorJob = scope.launch {
            delay(900)
            indicator = null
        }
    }
    val seekBy: (Long) -> Unit = { delta ->
        val current = if (playback.player.mediaItemCount > 0) {
            playback.player.currentPosition.coerceAtLeast(0L)
        } else {
            state.positionMs.coerceAtLeast(0L)
        }
        val duration = state.durationMs
        val target = if (duration > 0L) {
            (current + delta).coerceIn(0L, duration)
        } else {
            (current + delta).coerceAtLeast(0L)
        }
        playback.seekTo(target)
    }

    val uiState = when {
        track == null || status == LyricsStatus.IDLE -> LyricsUiState.EMPTY
        status == LyricsStatus.LOADING -> LyricsUiState.LOADING
        lines.isNotEmpty() -> LyricsUiState.SYNCED
        !plain.isNullOrBlank() -> LyricsUiState.PLAIN
        else -> LyricsUiState.NOT_FOUND
    }

    // When opened for the lock screen and the song has no lyrics, step out of
    // the way so the phone shows the user's normal lock screen.
    LaunchedEffect(fromLock, uiState, track?.id) {
        if (fromLock && (track == null || uiState == LyricsUiState.NOT_FOUND)) {
            onClose()
        }
    }

    BackHandler(onBack = onClose)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF08080C))
            // Swipe up or down anywhere: left half brightness, right half volume.
            // A tap is not consumed, so lyric line taps and buttons still work.
            .pointerInput(window) {
                val touchSlop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(
                        requireUnconsumed = false,
                        pass = PointerEventPass.Initial
                    )
                    val start = down.position
                    val heightPx = size.height.toFloat().coerceAtLeast(1f)
                    var mode = 0 // 0 = undecided, 1 = vertical swipe, 2 = ignore
                    var base = 0f
                    var brightnessSide = true
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break
                        if (pressed.size > 1) {
                            if (mode == 0) mode = 2
                            continue
                        }
                        val change = pressed[0]
                        if (mode == 0) {
                            val dx = change.position.x - start.x
                            val dy = change.position.y - start.y
                            if (abs(dy) > touchSlop && abs(dy) > abs(dx)) {
                                mode = 1
                                brightnessSide = start.x < size.width * 0.5f
                                base = if (brightnessSide) {
                                    currentScreenBrightness(context, window)
                                } else {
                                    currentMediaVolumeFraction(context)
                                }
                            } else if (abs(dx) > touchSlop) {
                                mode = 2
                            }
                        }
                        if (mode == 1) {
                            val totalDy = change.position.y - start.y
                            val fraction = (base - totalDy / (heightPx * 0.65f)).coerceIn(0f, 1f)
                            if (brightnessSide) {
                                val value = setScreenBrightness(window, fraction)
                                showIndicator(
                                    PlayerGestureIndicator(
                                        "Brightness ${(value * 100).roundToInt()}%",
                                        value
                                    )
                                )
                            } else {
                                val value = setMediaVolumeFraction(context, fraction)
                                showIndicator(
                                    PlayerGestureIndicator(
                                        "Volume ${(value * 100).roundToInt()}%",
                                        value
                                    )
                                )
                            }
                            change.consume()
                        }
                    }
                }
            }
    ) {
        LyricsBackdropBackground(
            backdrop = backdrop,
            thumbs = track?.thumbs ?: emptyList(),
            playing = state.playing,
            modifier = Modifier.fillMaxSize()
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = 20.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close lyrics",
                        tint = Color.White
                    )
                }
                Spacer(Modifier.width(4.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = track?.title ?: "Lyrics",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val artist = track?.artists?.joinToString(", ") { it.name }.orEmpty()
                    if (artist.isNotBlank()) {
                        Text(
                            text = artist,
                            color = Color.White.copy(alpha = 0.62f),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                val source = sources.getOrNull(selected)
                if (source != null) {
                    Text(
                        text = source.name,
                        color = Color.White.copy(alpha = 0.75f),
                        fontSize = 11.sp,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(MaterialTheme.shapes.small)
                            .background(Color.White.copy(alpha = 0.1f))
                            .clickable(enabled = sources.size > 1) { showSources = true }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Crossfade(
                targetState = uiState,
                animationSpec = tween(350),
                label = "lyricsState",
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) { current ->
                when (current) {
                    LyricsUiState.EMPTY -> CenterMessage("Play a song to see lyrics here.")
                    LyricsUiState.LOADING -> CenterMessage(
                        if (translating) "Translating lyrics…" else "♪ Searching lyrics…"
                    )
                    LyricsUiState.SYNCED -> SmoothLyricsList(
                        playback = playback,
                        lines = lines,
                        onSeek = { playback.seekTo(it) },
                        modifier = Modifier.fillMaxSize()
                    )
                    LyricsUiState.PLAIN -> LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(vertical = 24.dp)
                    ) {
                        item {
                            Text(
                                text = plain.orEmpty(),
                                modifier = Modifier.fillMaxWidth(),
                                color = Color.White.copy(alpha = 0.92f),
                                fontSize = 17.sp,
                                lineHeight = 27.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                    LyricsUiState.NOT_FOUND -> CenterMessage("No lyrics found for this song.")
                }
            }

            if (translating && uiState == LyricsUiState.SYNCED) {
                Text(
                    text = "Translating lyrics…",
                    color = Color.White.copy(alpha = 0.55f),
                    fontSize = 11.sp,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                )
            }

            // Playback progress and controls.
            if (track != null) {
                Column(Modifier.padding(bottom = 12.dp)) {
                    LyricsSeekBar(playback = playback)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { seekBy(-10_000L) }) {
                            Icon(
                                Icons.Rounded.Replay10,
                                contentDescription = "Back 10 seconds",
                                tint = Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.size(28.dp)
                            )
                        }
                        IconButton(onClick = { playback.skipPrevious() }) {
                            Icon(
                                Icons.Rounded.SkipPrevious,
                                contentDescription = "Previous",
                                tint = Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.size(30.dp)
                            )
                        }
                        IconButton(onClick = { playback.togglePlayPause() }) {
                            Icon(
                                imageVector = if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (state.playing) "Pause" else "Play",
                                tint = Color.White,
                                modifier = Modifier.size(38.dp)
                            )
                        }
                        IconButton(onClick = { playback.skipNext() }) {
                            Icon(
                                Icons.Rounded.SkipNext,
                                contentDescription = "Next",
                                tint = Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.size(30.dp)
                            )
                        }
                        IconButton(onClick = { seekBy(10_000L) }) {
                            Icon(
                                Icons.Rounded.Forward10,
                                contentDescription = "Forward 10 seconds",
                                tint = Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                }
            }
        }

        PlayerGestureIndicatorBadge(
            indicator = indicator,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .systemBarsPadding()
                .padding(top = 64.dp)
        )
    }

    if (showSources) {
        AlertDialog(
            onDismissRequest = { showSources = false },
            containerColor = Color(0xFF1A1A1E),
            title = { Text("Lyrics source", color = Color.White) },
            text = {
                Column {
                    sources.forEachIndexed { i, source ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    LyricsCoordinator.selectSource(i)
                                    showSources = false
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = i == selected,
                                onClick = {
                                    LyricsCoordinator.selectSource(i)
                                    showSources = false
                                }
                            )
                            Spacer(Modifier.width(6.dp))
                            Column {
                                Text(
                                    text = source.name,
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = when {
                                        source.hasTranslation -> "${source.syncLabel} · with translation"
                                        else -> source.syncLabel
                                    },
                                    color = Color.White.copy(alpha = 0.6f),
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSources = false }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun LyricsSeekBar(playback: PlaybackManager, modifier: Modifier = Modifier) {
    val state = playback.state
    val duration = state.durationMs.coerceAtLeast(0L)
    val durationNow by rememberUpdatedState(duration)
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    val fraction = if (dragging) dragFraction
    else if (duration > 0L) (state.positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val shown = if (dragging) (dragFraction * duration).toLong() else state.positionMs.coerceAtLeast(0L)
    Column(modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .pointerInput(playback) {
                    val width = size.width.coerceAtLeast(1)
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        dragging = true
                        dragFraction = (down.position.x / width).coerceIn(0f, 1f)
                        down.consume()
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                dragFraction = (change.position.x / width).coerceIn(0f, 1f)
                                change.consume()
                                if (!change.pressed) break
                            }
                        } finally {
                            val total = durationNow
                            if (total > 0L) playback.seekTo((dragFraction * total).toLong())
                            dragging = false
                        }
                    }
                },
            contentAlignment = Alignment.CenterStart
        ) {
            Canvas(Modifier.fillMaxWidth().height(if (dragging) 6.dp else 3.dp)) {
                val r = size.height / 2f
                val cy = size.height / 2f
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.22f),
                    cornerRadius = CornerRadius(r, r)
                )
                val w = size.width * fraction
                if (w > 0f) {
                    drawRoundRect(
                        color = Color.White,
                        size = Size(w, size.height),
                        cornerRadius = CornerRadius(r, r)
                    )
                }
                drawCircle(
                    color = Color.White,
                    radius = if (dragging) 8.dp.toPx() else 5.dp.toPx(),
                    center = Offset(w.coerceIn(0f, size.width), cy)
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        Row(Modifier.fillMaxWidth()) {
            Text(
                text = formatMs(shown),
                modifier = Modifier.weight(1f),
                color = Color.White.copy(alpha = 0.55f),
                fontSize = 11.sp
            )
            Text(
                text = formatMs(duration),
                color = Color.White.copy(alpha = 0.55f),
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun CenterMessage(text: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = Color.White.copy(alpha = 0.62f),
            fontSize = 15.sp,
            textAlign = TextAlign.Center
        )
    }
}
