package com.ytmrs.android.ui

import android.media.AudioManager
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.ytmrs.android.playback.PlaybackManager
import com.ytmrs.android.playback.PlaybackState
import com.ytmrs.android.playback.VideoPrefs
import com.ytmrs.android.playback.VideoQuality
import com.ytmrs.core.Track
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private data class GestureIndicator(val label: String, val progress: Float? = null)

private data class SeekFeedback(val side: Int, val text: String, val id: Int)

private class TapTracker {
    var lastTapAt = 0L
    var lastTapPos = Offset.Zero
    var pendingTap: Job? = null
}

/**
 * Separate fullscreen video screen. Uses the same ExoPlayer as Now Playing,
 * so rotation and fullscreen entry never restart or move playback.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun FullscreenVideo(playback: PlaybackManager, track: Track, onExit: () -> Unit) {
    val state = playback.state
    val context = LocalContext.current
    val view = LocalView.current
    val window = view.context.findActivity()?.window
    val scope = rememberCoroutineScope()
    val audioManager: AudioManager? = remember {
        context.getSystemService(AudioManager::class.java)
    }

    var controlsVisible by remember { mutableStateOf(true) }
    var locked by remember { mutableStateOf(false) }
    var zoomFill by remember { mutableStateOf(false) }
    var draggingSeek by remember { mutableStateOf(false) }
    var qualityMenuOpen by remember { mutableStateOf(false) }
    var quality by remember { mutableStateOf(VideoPrefs.get(context)) }
    var indicator by remember { mutableStateOf<GestureIndicator?>(null) }
    var indicatorJob by remember { mutableStateOf<Job?>(null) }
    var burstSide by remember { mutableIntStateOf(0) }
    var burstMs by remember { mutableIntStateOf(0) }
    var burstBase by remember { mutableLongStateOf(0L) }
    var burstResetJob by remember { mutableStateOf<Job?>(null) }
    var feedback by remember { mutableStateOf<SeekFeedback?>(null) }
    var feedbackSeq by remember { mutableIntStateOf(0) }
    val tapTracker = remember { TapTracker() }

    val originalBrightness = remember {
        window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    }
    val systemBrightness = remember {
        runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
        }.getOrDefault(0.5f)
    }

    fun showIndicator(text: String, progress: Float? = null) {
        indicator = GestureIndicator(text, progress)
        indicatorJob?.cancel()
        indicatorJob = scope.launch {
            delay(900)
            indicator = null
        }
    }

    fun handleDoubleTap(leftSide: Boolean) {
        val side = if (leftSide) -1 else 1
        val continuing = burstSide == side && burstMs > 0
        val current = playback.player.currentPosition.coerceAtLeast(0L)
        val base = if (continuing) burstBase else if (current > 0L) current else state.positionMs.coerceAtLeast(0L)
        val total = if (continuing) burstMs + 10_000 else 10_000
        val duration = state.durationMs
        val target = if (duration > 0L) {
            (base + side * total).coerceIn(0L, duration)
        } else {
            (base + side * total).coerceAtLeast(0L)
        }
        playback.seekTo(target)
        if (!continuing) burstBase = base
        burstSide = side
        burstMs = total
        feedbackSeq++
        feedback = SeekFeedback(
            side = side,
            text = (if (side < 0) "-" else "+") + "${total / 1000}s",
            id = feedbackSeq
        )
        burstResetJob?.cancel()
        burstResetJob = scope.launch {
            delay(1000)
            burstSide = 0
            burstMs = 0
            feedback = null
        }
    }

    // Immersive mode: hide both bars and bring them back on exit.
    DisposableEffect(view) {
        val win = view.context.findActivity()?.window
        val controller = win?.let { WindowCompat.getInsetsController(it, view) }
        controller?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    // Keep the screen on only while the video is actually playing.
    DisposableEffect(window, state.playing) {
        if (window != null) {
            if (state.playing) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Restore the original window brightness on exit.
    DisposableEffect(window) {
        onDispose {
            if (window != null) {
                val attrs = window.attributes
                attrs.screenBrightness = originalBrightness
                window.attributes = attrs
            }
        }
    }

    LaunchedEffect(locked) {
        if (locked) {
            controlsVisible = false
            qualityMenuOpen = false
        }
    }

    // Auto-hide 3s while playing. Stay visible when paused, dragging, locked, menu open or gesturing.
    LaunchedEffect(controlsVisible, state.playing, draggingSeek, locked, qualityMenuOpen, state.error, indicator) {
        if (controlsVisible && state.playing && !draggingSeek && !locked && !qualityMenuOpen &&
            state.error == null && indicator == null
        ) {
            delay(3000)
            controlsVisible = false
        }
    }

    val availableQualities = remember(state.videoMaxHeight) {
        val max = state.videoMaxHeight
        if (max <= 0) {
            listOf(VideoQuality.AUTO)
        } else {
            listOf(VideoQuality.AUTO) + VideoQuality.entries.filter {
                it != VideoQuality.AUTO && it.maxHeight <= max
            }
        }
    }

    val artistText = remember(track.artists) {
        track.artists.joinToString(", ") { it.name }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (state.videoHeight > 0) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        setShutterBackgroundColor(android.graphics.Color.BLACK)
                        player = playback.player
                    }
                },
                update = { pv ->
                    if (pv.player !== playback.player) pv.player = playback.player
                    pv.resizeMode = if (zoomFill) {
                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    } else {
                        AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                ThumbImage(
                    thumbs = track.thumbs,
                    modifier = Modifier.size(220.dp),
                    minPx = 480
                )
            }
        }

        // Gesture surface sits under the controls, so touches on buttons and the seek bar never reach it.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(locked, state.durationMs) {
                    if (locked) return@pointerInput
                    val doubleTapTimeout = viewConfiguration.doubleTapTimeoutMillis
                    val tapSlop = viewConfiguration.touchSlop
                    val edgePx = 24.dp.toPx()
                    val doubleTapDistance = 48.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val startPos = down.position
                        val width = size.width.toFloat()
                        val height = size.height.toFloat()
                        var mode = 0 // 0 = tap/undecided, 1 = vertical swipe, 2 = pinch, 3 = ignored
                        var lastY = startPos.y
                        var pinchStart = 0f
                        var pinchDone = false
                        var swipeLeft = false
                        var swipeBase = 0f
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break
                            if (pressed.size >= 2) {
                                if (mode == 0 || mode == 1) {
                                    mode = 2
                                    pinchStart = (pressed[0].position - pressed[1].position)
                                        .getDistance()
                                        .coerceAtLeast(1f)
                                    pinchDone = false
                                }
                                if (mode == 2 && !pinchDone && pinchStart > 0f) {
                                    val dist = (pressed[0].position - pressed[1].position).getDistance()
                                    val ratio = dist / pinchStart
                                    if (ratio > 1.25f || ratio < 0.8f) {
                                        pinchDone = true
                                        zoomFill = !zoomFill
                                        showIndicator(if (zoomFill) "Zoom to fill" else "Fit")
                                    }
                                }
                                pressed.forEach { it.consume() }
                                continue
                            }
                            val change = pressed[0]
                            if (mode == 0) {
                                val moved = (change.position - startPos).getDistance()
                                if (moved > tapSlop) {
                                    val onSystemEdge = startPos.x <= edgePx || startPos.x >= width - edgePx
                                    if (onSystemEdge) {
                                        mode = 3
                                    } else {
                                        mode = 1
                                        swipeLeft = startPos.x < width * 0.5f
                                        lastY = change.position.y
                                        swipeBase = if (swipeLeft) {
                                            val wb = window?.attributes?.screenBrightness ?: -1f
                                            if (wb >= 0f) wb else systemBrightness
                                        } else {
                                            val max = audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                                ?.coerceAtLeast(1) ?: 1
                                            (audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0)
                                                .toFloat() / max
                                        }
                                    }
                                }
                            }
                            if (mode == 1) {
                                val dy = change.position.y - lastY
                                lastY = change.position.y
                                if (dy != 0f) {
                                    val totalDy = change.position.y - startPos.y
                                    val fraction = (swipeBase - totalDy / (height * 0.65f)).coerceIn(0f, 1f)
                                    if (swipeLeft) {
                                        window?.let { win ->
                                            val attrs = win.attributes
                                            attrs.screenBrightness = fraction.coerceAtLeast(0.01f)
                                            win.attributes = attrs
                                        }
                                        showIndicator("Brightness ${(fraction * 100).roundToInt()}%", fraction)
                                    } else {
                                        val max = audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                            ?.coerceAtLeast(1) ?: 1
                                        val target = (fraction * max).roundToInt().coerceIn(0, max)
                                        runCatching {
                                            audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
                                        }
                                        showIndicator("Volume ${(target * 100 / max)}%", fraction)
                                    }
                                }
                                change.consume()
                            }
                        }
                        if (mode == 0) {
                            val now = SystemClock.uptimeMillis()
                            val isDouble = tapTracker.lastTapAt > 0L &&
                                now - tapTracker.lastTapAt <= doubleTapTimeout + 80L &&
                                (startPos - tapTracker.lastTapPos).getDistance() <= doubleTapDistance
                            if (isDouble) {
                                tapTracker.lastTapAt = 0L
                                tapTracker.pendingTap?.cancel()
                                tapTracker.pendingTap = null
                                handleDoubleTap(startPos.x < width * 0.5f)
                            } else {
                                tapTracker.lastTapAt = now
                                tapTracker.lastTapPos = startPos
                                tapTracker.pendingTap?.cancel()
                                tapTracker.pendingTap = scope.launch {
                                    delay(doubleTapTimeout.toLong() + 60L)
                                    tapTracker.lastTapAt = 0L
                                    if (!locked) controlsVisible = !controlsVisible
                                }
                            }
                        }
                    }
                }
        )

        if (state.loading || state.buffering) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center).size(48.dp),
                color = Color.White,
                strokeWidth = 3.dp
            )
        }

        val error = state.error
        if (!error.isNullOrBlank()) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = error,
                    color = Color.White,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(12.dp))
                Button(onClick = { playback.retryPlayback() }) {
                    Text("Retry")
                }
            }
        }

        feedback?.let { fb ->
            Box(Modifier.fillMaxSize()) {
                SeekRipple(
                    feedback = fb,
                    modifier = Modifier
                        .align(if (fb.side < 0) Alignment.CenterStart else Alignment.CenterEnd)
                        .fillMaxHeight()
                        .fillMaxWidth(0.5f)
                )
            }
        }

        indicator?.let { ind ->
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(top = 64.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.Black.copy(alpha = 0.66f))
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = ind.label,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
                if (ind.progress != null) {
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
                                .fillMaxWidth(ind.progress.coerceIn(0f, 1f))
                                .height(4.dp)
                                .background(Color.White)
                        )
                    }
                }
            }
        }

        if (!locked && controlsVisible) {
            // Light scrims keep the controls readable over bright video.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.62f), Color.Transparent)
                        )
                    )
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(190.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                        )
                    )
            )
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.16f)))

            // Top: back, title, artist, quality, lock.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onExit) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Exit fullscreen video",
                        tint = Color.White
                    )
                }
                Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                    Text(
                        text = track.title,
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (artistText.isNotBlank()) {
                        Text(
                            text = artistText,
                            color = Color.White.copy(alpha = 0.76f),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Box {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.14f))
                            .clickable { qualityMenuOpen = true }
                            .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = quality.label,
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Icon(
                            imageVector = Icons.Rounded.ArrowDropDown,
                            contentDescription = "Video quality",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = qualityMenuOpen,
                        onDismissRequest = { qualityMenuOpen = false }
                    ) {
                        availableQualities.forEach { q ->
                            DropdownMenuItem(
                                text = { Text(q.label) },
                                leadingIcon = {
                                    RadioButton(
                                        selected = quality == q,
                                        onClick = null
                                    )
                                },
                                onClick = {
                                    quality = q
                                    qualityMenuOpen = false
                                    controlsVisible = true
                                    VideoPrefs.set(context, q)
                                    playback.reapplyVideoQuality()
                                }
                            )
                        }
                    }
                }
                IconButton(onClick = {
                    locked = true
                    controlsVisible = false
                }) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "Lock controls",
                        tint = Color.White
                    )
                }
            }

            // Centre: previous, play/pause, next. Same buttons and animation as Now Playing.
            Row(
                modifier = Modifier.align(Alignment.Center),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SkipButton(
                    previous = true,
                    trigger = state.skipSignal.prev,
                    onClick = {
                        controlsVisible = true
                        playback.skipPrevious()
                    },
                    buttonSize = 52.dp,
                    iconWidth = 30.dp,
                    iconHeight = 22.dp
                )
                Spacer(Modifier.width(22.dp))
                PlayPauseButton(
                    playing = state.playing,
                    loading = state.loading || state.buffering,
                    onClick = {
                        controlsVisible = true
                        playback.togglePlayPause()
                    },
                    buttonSize = 64.dp
                )
                Spacer(Modifier.width(22.dp))
                SkipButton(
                    previous = false,
                    trigger = state.skipSignal.next,
                    onClick = {
                        controlsVisible = true
                        playback.skipNext()
                    },
                    buttonSize = 52.dp,
                    iconWidth = 30.dp,
                    iconHeight = 22.dp
                )
            }

            // Bottom: seek bar with buffered progress, elapsed and remaining time.
            FullscreenSeekBar(
                playback = playback,
                state = state,
                onDraggingChanged = { dragging ->
                    draggingSeek = dragging
                    if (dragging) controlsVisible = true
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 18.dp, vertical = 8.dp)
            )
        }

        if (locked) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(8.dp)
            ) {
                IconButton(
                    onClick = {
                        locked = false
                        controlsVisible = true
                    },
                    modifier = Modifier.background(Color.Black.copy(alpha = 0.45f), CircleShape)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LockOpen,
                        contentDescription = "Unlock controls",
                        tint = Color.White
                    )
                }
            }
        }
    }
}

@Composable
private fun SeekRipple(feedback: SeekFeedback, modifier: Modifier = Modifier) {
    key(feedback.id) {
        val progress = remember { Animatable(0f) }
        LaunchedEffect(feedback.id) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(520))
        }
        Box(modifier, contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .size(104.dp)
                    .graphicsLayer {
                        val p = progress.value
                        val s = 0.75f + 0.45f * p
                        scaleX = s
                        scaleY = s
                        alpha = 1f - p * 0.65f
                    }
                    .background(Color.Black.copy(alpha = 0.42f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = feedback.text,
                    color = Color.White,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun FullscreenSeekBar(
    playback: PlaybackManager,
    state: PlaybackState,
    onDraggingChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val duration = state.durationMs.coerceAtLeast(0L)
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    val fraction = when {
        dragging -> dragFraction
        duration > 0L -> (state.positionMs.toFloat() / duration).coerceIn(0f, 1f)
        else -> 0f
    }
    val shown = if (dragging) (dragFraction * duration).toLong() else state.positionMs.coerceAtLeast(0L)
    val remaining = if (duration > 0L) (duration - shown).coerceAtLeast(0L) else 0L
    val bufferedFraction = if (duration > 0L) {
        (state.bufferedMs.toFloat() / duration).coerceIn(0f, 1f).coerceAtLeast(fraction)
    } else {
        0f
    }
    val activeColor = MaterialTheme.colorScheme.primary

    Column(modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .pointerInput(duration) {
                    fun seekToX(x: Float) {
                        dragFraction = (x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        dragging = true
                        onDraggingChanged(true)
                        seekToX(down.position.x)
                        down.consume()
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.pressed) seekToX(change.position.x)
                            change.consume()
                            if (!change.pressed) break
                        }
                        if (duration > 0L) playback.seekTo((dragFraction * duration).toLong())
                        dragging = false
                        onDraggingChanged(false)
                    }
                },
            contentAlignment = Alignment.CenterStart
        ) {
            Canvas(Modifier.fillMaxWidth().height(22.dp)) {
                val h = if (dragging) 7.dp.toPx() else 4.dp.toPx()
                val r = h / 2f
                val cy = size.height / 2f
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.22f),
                    topLeft = Offset(0f, cy - r),
                    size = Size(size.width, h),
                    cornerRadius = CornerRadius(r, r)
                )
                val bufferedW = size.width * bufferedFraction
                if (bufferedW > 0f) {
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.42f),
                        topLeft = Offset(0f, cy - r),
                        size = Size(bufferedW, h),
                        cornerRadius = CornerRadius(r, r)
                    )
                }
                val playedW = size.width * fraction
                if (playedW > 0f) {
                    drawRoundRect(
                        color = activeColor,
                        topLeft = Offset(0f, cy - r),
                        size = Size(playedW, h),
                        cornerRadius = CornerRadius(r, r)
                    )
                }
                drawCircle(
                    color = Color.White,
                    radius = if (dragging) 9.dp.toPx() else 6.dp.toPx(),
                    center = Offset(playedW.coerceIn(0f, size.width), cy)
                )
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Text(
                text = formatMs(shown),
                color = Color.White.copy(alpha = 0.9f),
                fontSize = 12.sp
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "-" + formatMs(remaining),
                color = Color.White.copy(alpha = 0.82f),
                fontSize = 12.sp
            )
        }
    }
}
