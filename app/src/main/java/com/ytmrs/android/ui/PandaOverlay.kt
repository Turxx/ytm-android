package com.ytmrs.android.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.window.Dialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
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
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ytmrs.android.CoreClient
import com.ytmrs.android.PandaPrefs
import com.ytmrs.android.PandaSignal
import com.ytmrs.android.PandaSignals
import com.ytmrs.android.RecentStore
import com.ytmrs.android.jam.JamManager
import com.ytmrs.android.local.LocalLibrary
import com.ytmrs.android.downloads.DownloadManager
import com.ytmrs.android.playback.PlaybackManager
import com.ytmrs.android.transfer.ImportedPlaylists
import com.ytmrs.core.SearchFilter
import com.ytmrs.core.Track
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

/** Seek bar place on the Now Playing screen, in root pixels. */
object PandaTimelineState {
    var bounds by mutableStateOf<Rect?>(null)
}

/** Debug commands from the Settings page to test each mascot state. */
object PandaDebug {
    var serial by mutableIntStateOf(0)
        private set
    var state by mutableStateOf<PandaState?>(null)
        private set
    var ask by mutableStateOf(false)
        private set

    fun trigger(state: PandaState) {
        this.state = state
        this.ask = false
        serial++
    }

    fun triggerAsk() {
        this.state = null
        this.ask = true
        serial++
    }
}

/** Speech shown in the bubble next to the panda. */
private sealed interface PandaSpeech {
    data class Greeting(val text: String) : PandaSpeech
    data class Ask(val title: String, val items: List<Track>) : PandaSpeech
}

private sealed interface PandaEvent {
    data class SongEnded(val queueEnded: Boolean) : PandaEvent
    data class Debug(val state: PandaState) : PandaEvent
    data object DebugAsk : PandaEvent
    data object TapAsk : PandaEvent
}

private const val WALK_MIN_MS = 120_000L
private const val WALK_MAX_MS = 240_000L

/**
 * One reusable panda overlay used on every screen.
 *
 * On normal screens the panda clings to a bamboo stalk flush with the right
 * screen edge. On the Now Playing screen it stands on the seek bar and wears
 * glasses. It never captures touches: only the buttons inside the speech
 * bubble do.
 *
 * States: Clinging, Waving, ClimbingDown, Walking, Standing, Asking.
 */
@Composable
fun PandaOverlay(
    playback: PlaybackManager,
    nowPlaying: Boolean,
    bottomReserved: Dp = 140.dp,
) {
    val context = LocalContext.current
    val playbackState = playback.state
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val owner = LocalLifecycleOwner.current
    var resumed by remember {
        mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    var motionEnabled by remember { mutableStateOf(animationsEnabledNow(context)) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    resumed = true
                    motionEnabled = animationsEnabledNow(context)
                }
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> resumed = false
                else -> {}
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    // Shared animation clock. It stops when the app is in the background or
    // when the system "Remove animations" setting is on.
    val seconds = remember { mutableFloatStateOf(0f) }
    val cycle = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(resumed, motionEnabled) {
        if (!resumed || !motionEnabled) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                val dt = ((now - last) / 1_000_000_000f).coerceAtMost(0.05f)
                last = now
                seconds.floatValue += dt
                cycle.floatValue = (cycle.floatValue + dt * 1.1f) % 1f
            }
        }
    }

    // Local time greeting and the morning look (05:00 - 11:59 has no hat).
    val hour = remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }
    val morning = hour in 5..11
    val greetingText = remember { greetingFor(hour) }
    var speech by remember { mutableStateOf<PandaSpeech?>(PandaSpeech.Greeting(greetingText)) }
    var askDeferred by remember { mutableStateOf<CompletableDeferred<Unit>?>(null) }
    LaunchedEffect(speech) {
        val current = speech
        if (current is PandaSpeech.Greeting) {
            delay(4000)
            if (speech == current) speech = null
        }
    }
    // Hide the ask bubble as soon as playback starts.
    LaunchedEffect(playbackState.playing, playbackState.current?.id) {
        if (playbackState.playing && speech is PandaSpeech.Ask) {
            askDeferred?.complete(Unit)
        }
    }

    val dismissSpeech: () -> Unit = {
        val pending = askDeferred
        if (pending != null) pending.complete(Unit) else speech = null
    }
    var showPlaylistFor by remember { mutableStateOf<Track?>(null) }
    val pickTrack: (Track) -> Unit = { track ->
        val pending = askDeferred
        if (pending != null) pending.complete(Unit) else speech = null
        scope.launch {
            if (JamManager.isGuest()) {
                JamManager.requestAdd(track, next = true)
            } else {
                playback.playNow(track)
            }
        }
    }
    val queueTrack: (Track) -> Unit = { track ->
        scope.launch {
            if (JamManager.isGuest()) {
                JamManager.requestAdd(track, next = false)
            } else {
                playback.addToQueue(track, next = false)
            }
        }
    }
    val playlistTrack: (Track) -> Unit = { track ->
        showPlaylistFor = track
    }
    val downloadTrack: (Track) -> Unit = { track ->
        if (!LocalLibrary.isLocal(track.id)) {
            DownloadManager.download(context, track)
        }
    }

    // Engine states.
    var pandaState by remember { mutableStateOf(PandaState.CLINGING) }
    val pos = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var placed by remember { mutableStateOf(false) }
    val edgeSide = 1 // 1 = right edge, -1 = left edge
    var clingY by remember { mutableFloatStateOf(Float.NaN) }
    var timelineStandX by remember { mutableFloatStateOf(-1f) }
    var userPos by remember { mutableStateOf<Offset?>(null) }
    var dragging by remember { mutableStateOf(false) }
    val askActive = rememberUpdatedState(askDeferred != null)
    val events = remember { Channel<PandaEvent>(Channel.UNLIMITED) }

    // Player signals always collect while the panda is enabled.
    LaunchedEffect(Unit) {
        PandaSignals.events.collect { signal ->
            if (signal is PandaSignal.SongEnded) {
                events.trySend(PandaEvent.SongEnded(signal.queueEnded))
            }
        }
    }
    val debugSerial = PandaDebug.serial
    LaunchedEffect(debugSerial) {
        if (debugSerial > 0) {
            if (PandaDebug.ask) events.trySend(PandaEvent.DebugAsk)
            else PandaDebug.state?.let { events.trySend(PandaEvent.Debug(it)) }
        }
    }

    val tl = PandaTimelineState.bounds

    // Keep the standing panda on the seek bar when the page scrolls.
    LaunchedEffect(tl) {
        if (nowPlaying && tl != null && placed && userPos == null &&
            (pandaState == PandaState.STANDING || pandaState == PandaState.ASKING || pandaState == PandaState.WAVING)
        ) {
            val sizePxNow = with(density) { 72.dp.toPx() }
            val y = tl.center.y - sizePxNow * 0.90f
            if (abs(pos.value.y - y) > 1f && abs(pos.value.x) >= 0f) {
                pos.snapTo(Offset(pos.value.x, y))
            }
        }
    }

    if (nowPlaying && tl == null) {
        // Wait for the seek bar to report its place on the first frame.
        return
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wPx = constraints.maxWidth.toFloat()
        val hPx = constraints.maxHeight.toFloat()
        val safe = WindowInsets.safeDrawing
        val topInsetPx = safe.getTop(density).toFloat()
        val bottomInsetPx = safe.getBottom(density).toFloat()
        val marginPx = with(density) { 4.dp.toPx() }
        val gapPx = with(density) { 5.dp.toPx() }
        val sizeDp = if (nowPlaying) 72.dp else 84.dp
        val sizePx = with(density) { sizeDp.toPx() }
        val reservedPx = with(density) { bottomReserved.toPx() }
        val topPx = topInsetPx + marginPx
        val bottomPx = (hPx - bottomInsetPx - reservedPx - marginPx - sizePx).coerceAtLeast(topPx)
        val spanY = (bottomPx - topPx).coerceAtLeast(1f)
        val edgeOverlap = sizePx * 0.135f
        val edgeLeftX = -edgeOverlap
        val edgeRightX = wPx - sizePx + edgeOverlap
        val edgeX = if (edgeSide < 0) edgeLeftX else edgeRightX

        LaunchedEffect(motionEnabled, resumed, nowPlaying, wPx, hPx, topPx, bottomPx, userPos, dragging) {
            if (dragging) return@LaunchedEffect
            val onTimeline = nowPlaying
            val groundY = bottomPx

            if (onTimeline) {
                var guard = 0
                while (PandaTimelineState.bounds == null && guard < 240) {
                    delay(16)
                    guard++
                }
            }

            fun timelineY(): Float {
                val b = PandaTimelineState.bounds ?: Rect(0f, hPx * 0.5f, wPx, hPx * 0.5f)
                return b.center.y - sizePx * 0.90f
            }

            fun timelineXRange(): Pair<Float, Float> {
                val b = PandaTimelineState.bounds ?: Rect(0f, 0f, wPx, 0f)
                val minX = b.left + sizePx * 0.22f
                val maxX = (b.right - sizePx * 0.70f).coerceAtLeast(minX)
                return minX to maxX
            }

            fun basePos(): Offset {
                val up = userPos
                if (up != null) {
                    return Offset(
                        up.x.coerceIn(0f, (wPx - sizePx).coerceAtLeast(0f)),
                        up.y.coerceIn(topPx, bottomPx)
                    )
                }
                if (onTimeline) {
                    val (minX, maxX) = timelineXRange()
                    if (timelineStandX < 0f) timelineStandX = minX + (maxX - minX) * 0.76f
                    timelineStandX = timelineStandX.coerceIn(minX, maxX)
                    return Offset(timelineStandX, timelineY())
                }
                if (clingY.isNaN()) clingY = topPx + spanY * 0.52f
                clingY = clingY.coerceIn(topPx, bottomPx)
                return Offset(edgeX, clingY)
            }

            fun baseState(): PandaState =
                if (onTimeline) PandaState.STANDING else PandaState.CLINGING

            if (!motionEnabled || !resumed) {
                // Still panda, no animation jobs.
                val target = basePos()
                pos.snapTo(target)
                if (onTimeline) timelineStandX = target.x else clingY = target.y
                pandaState = baseState()
                placed = true
                return@LaunchedEffect
            }

            // Place, or move smoothly between the screen edge and the timeline.
            val settleTarget = basePos()
            if (!placed) {
                pos.snapTo(settleTarget)
                placed = true
                pandaState = baseState()
            } else {
                if (abs(pos.value.x - settleTarget.x) > 2f || abs(pos.value.y - settleTarget.y) > 2f) {
                    pandaState = PandaState.CLIMBING_DOWN
                    pos.animateTo(settleTarget, tween(480, easing = FastOutSlowInEasing))
                } else {
                    pos.snapTo(settleTarget)
                }
                pandaState = baseState()
            }

            var lastWaveAt = 0L

            suspend fun waveOnce() {
                val now = System.currentTimeMillis()
                if (now - lastWaveAt < 1500L) return
                lastWaveAt = now
                pandaState = PandaState.WAVING
                delay(1700)
                if (pandaState == PandaState.WAVING) pandaState = baseState()
            }

            suspend fun loadPicks(): Pair<String, List<Track>> {
                val st = playback.state
                val cur = st.current
                val currentId = cur?.id
                val artists = cur?.artists?.map { it.name.trim() }?.filter { it.isNotBlank() }.orEmpty()
                val local = LocalLibrary.tracks.map { LocalLibrary.toTrack(it) }
                val recent = withContext(Dispatchers.IO) { RecentStore.load(context) }
                val queue = st.queue
                val title = when {
                    artists.isNotEmpty() -> "More from ${artists.joinToString(", ")}"
                    else -> "What should I play next?"
                }
                if (artists.isEmpty()) {
                    val fallback = (recent + queue + local)
                        .distinctBy { it.id }
                        .filter { it.id != currentId }
                        .shuffled()
                        .take(3)
                    return title to fallback
                }
                fun byArtist(t: Track): Boolean {
                    if (t.id == currentId) return false
                    return t.artists.any { a -> artists.any { n -> a.name.trim().equals(n, ignoreCase = true) } }
                }
                val pool = (queue + recent + local)
                    .distinctBy { it.id }
                    .filter { t -> byArtist(t) }
                    .shuffled()
                    .toMutableList()
                if (pool.size < 3) {
                    // Ask the music source for more songs by the same artist.
                    val primary = artists.first()
                    val found = runCatching {
                        withContext(Dispatchers.IO) {
                            CoreClient.io { search(primary, SearchFilter.SONGS) }.tracks
                        }
                    }.getOrDefault(emptyList())
                    pool.addAll(found.filter { t -> byArtist(t) && pool.none { it.id == t.id } })
                }
                if (pool.size < 3) {
                    // Fill the rest with the next song in the queue, then history/library.
                    val next = queue.getOrNull(st.index + 1)
                    if (next != null && next.id != currentId && pool.none { it.id == next.id }) pool.add(next)
                    for (t in (recent + local)) {
                        if (pool.size >= 3) break
                        if (t.id != currentId && pool.none { it.id == t.id }) pool.add(t)
                    }
                }
                return title to pool.distinctBy { it.id }.take(3)
            }

            suspend fun maybeAsk(force: Boolean = false) {
                pandaState = PandaState.ASKING
                val pending = CompletableDeferred<Unit>()
                askDeferred = pending
                pending.await()
                if (askDeferred === pending) askDeferred = null
                pandaState = baseState()
            }

            suspend fun walkTimeline() {
                val b = PandaTimelineState.bounds ?: return
                val minX = b.left + sizePx * 0.22f
                val maxX = (b.right - sizePx * 0.70f).coerceAtLeast(minX)
                val y = b.center.y - sizePx * 0.90f
                val cur = pos.value.x
                val span = (maxX - minX).coerceAtLeast(1f)
                var target = minX + Random.nextFloat() * span
                if (abs(target - cur) < span * 0.25f) {
                    target = if (cur - minX > maxX - cur) minX + span * 0.1f else minX + span * 0.9f
                }
                pandaState = PandaState.WALKING
                val frac = (abs(target - cur) / span).coerceIn(0f, 1f)
                pos.animateTo(
                    Offset(target, y),
                    tween(durationMillis = (900 + 1500 * frac).toInt(), easing = FastOutSlowInEasing)
                )
                timelineStandX = target
                delay(700)
                if (pandaState == PandaState.WALKING) pandaState = baseState()
            }

            suspend fun walkEdge() {
                if (onTimeline) return
                val saveY = pos.value.y.coerceIn(topPx, bottomPx)
                pandaState = PandaState.CLIMBING_DOWN
                pos.animateTo(Offset(edgeX, groundY), tween(1200, easing = LinearEasing))
                pandaState = PandaState.WALKING
                val minX = with(density) { 8.dp.toPx() }
                val maxX = (wPx - sizePx - minX).coerceAtLeast(minX)
                val target = (wPx * (0.44f + Random.nextFloat() * 0.16f) - sizePx * 0.5f)
                    .coerceIn(minX, maxX)
                val dist = abs(target - pos.value.x)
                val dur = (1100 + 1300 * (dist / wPx).coerceIn(0f, 1f)).toInt()
                pos.animateTo(Offset(target, groundY), tween(dur, easing = FastOutSlowInEasing))
                delay(900)
                pos.animateTo(Offset(edgeX, groundY), tween(dur, easing = FastOutSlowInEasing))
                pandaState = PandaState.CLIMBING_DOWN
                pos.animateTo(Offset(edgeX, saveY), tween(1100, easing = LinearEasing))
                clingY = saveY
                pandaState = baseState()
            }

            suspend fun handleDebug(target: PandaState) {
                when (target) {
                    PandaState.CLINGING -> {
                        if (!onTimeline) {
                            pandaState = PandaState.CLIMBING_DOWN
                            pos.animateTo(Offset(edgeX, clingY.coerceIn(topPx, bottomPx)), tween(300, easing = FastOutSlowInEasing))
                        }
                        pandaState = baseState()
                    }
                    PandaState.WAVING -> waveOnce()
                    PandaState.CLIMBING_DOWN -> {
                        if (onTimeline) {
                            pandaState = PandaState.WALKING
                            delay(1200)
                            pandaState = baseState()
                        } else {
                            pandaState = PandaState.CLIMBING_DOWN
                            val y0 = pos.value.y.coerceIn(topPx, bottomPx)
                            val ty = (y0 - spanY * 0.18f).coerceAtLeast(topPx)
                            pos.animateTo(Offset(edgeX, ty), tween(700, easing = LinearEasing))
                            pos.animateTo(Offset(edgeX, y0), tween(700, easing = LinearEasing))
                            pandaState = baseState()
                        }
                    }
                    PandaState.WALKING -> if (onTimeline) walkTimeline() else walkEdge()
                    PandaState.STANDING -> {
                        pandaState = if (onTimeline) PandaState.STANDING else PandaState.CLINGING
                    }
                    PandaState.ASKING -> maybeAsk(force = true)
                }
            }

            var nextWalkAt = 0L
            var wasPlaying = false
            var idleAsked = false
            while (isActive) {
                val ps = playback.state
                val playing = ps.playing
                val nowMs = System.currentTimeMillis()
                if (playing && !wasPlaying) {
                    nextWalkAt = nowMs + Random.nextLong(WALK_MIN_MS, WALK_MAX_MS)
                    idleAsked = false
                }
                wasPlaying = playing
                val waitMs = if (playing) (nextWalkAt - nowMs).coerceAtLeast(50L) else 1500L
                val event = withTimeoutOrNull(waitMs) { events.receive() }
                when (event) {
                    is PandaEvent.SongEnded -> {
                        // Wave once, then ask what to play next after every song.
                        waveOnce()
                        maybeAsk(force = true)
                    }
                    is PandaEvent.Debug -> handleDebug(event.state)
                    PandaEvent.DebugAsk, PandaEvent.TapAsk -> maybeAsk(force = true)
                    null -> {
                        val nowAfter = System.currentTimeMillis()
                        if (playing && nowAfter >= nextWalkAt) {
                            nextWalkAt = nowAfter + Random.nextLong(WALK_MIN_MS, WALK_MAX_MS)
                            if (speech == null && userPos == null) {
                                if (onTimeline) walkTimeline() else walkEdge()
                            }
                        } else if (!playing && playback.state.current == null &&
                            speech == null && askDeferred == null && !idleAsked
                        ) {
                            idleAsked = true
                            maybeAsk(force = true)
                        }
                    }
                }
            }
        }

        // Panda. Drag to place it anywhere; tap to show song suggestions.
        val freelyPlaced = userPos != null
        PandaMascot(
            pose = pandaState,
            modifier = Modifier
                .size(sizeDp)
                .offset { IntOffset(pos.value.x.roundToInt(), pos.value.y.roundToInt()) }
                .pointerInput(wPx, topPx, bottomPx) {
                    detectTapGestures {
                        if (!askActive.value) {
                            events.trySend(PandaEvent.TapAsk)
                        }
                    }
                }
                .pointerInput(wPx, hPx, topPx, bottomPx) {
                    detectDragGestures(
                        onDragStart = {
                            dragging = true
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            scope.launch {
                                val cur = pos.value
                                val nx = (cur.x + dragAmount.x).coerceIn(0f, (wPx - sizePx).coerceAtLeast(0f))
                                val ny = (cur.y + dragAmount.y).coerceIn(topPx, bottomPx)
                                pos.snapTo(Offset(nx, ny))
                            }
                        },
                        onDragEnd = {
                            userPos = pos.value
                            dragging = false
                        },
                        onDragCancel = {
                            userPos = pos.value
                            dragging = false
                        }
                    )
                },
            clock = { seconds.floatValue },
            cycle = { cycle.floatValue },
            hat = !morning,
            glasses = nowPlaying,
            onTimeline = nowPlaying || freelyPlaced,
            mirror = edgeSide > 0 && !nowPlaying && !freelyPlaced,
            showShadow = !nowPlaying && !freelyPlaced && pandaState == PandaState.WALKING
        )

        // Speech bubble.
        val currentSpeech = speech
        if (currentSpeech is PandaSpeech.Greeting) {
            var bubbleHeight by remember { mutableIntStateOf(0) }
            val bubbleWidthDp = 178.dp
            val bubbleWidthPx = with(density) { bubbleWidthDp.toPx() }
            PandaBubble(
                speech = currentSpeech,
                onDismiss = dismissSpeech,
                onPick = pickTrack,
                onQueue = queueTrack,
                onPlaylist = playlistTrack,
                onDownload = downloadTrack,
                modifier = Modifier
                    .width(bubbleWidthDp)
                    .onSizeChanged { bubbleHeight = it.height }
                    .offset {
                        val p = pos.value
                        if (nowPlaying) {
                            val centerX = p.x + sizePx * 0.5f
                            val bx = (centerX - bubbleWidthPx / 2f)
                                .coerceIn(marginPx, (wPx - bubbleWidthPx - marginPx).coerceAtLeast(marginPx))
                            val by = (p.y - bubbleHeight - gapPx).coerceAtLeast(topPx)
                            IntOffset(bx.roundToInt(), by.roundToInt())
                        } else {
                            val pandaCenter = p.x + sizePx * 0.5f
                            val placeRight = pandaCenter < wPx * 0.5f
                            val bx = if (placeRight) p.x + sizePx * 0.76f + gapPx
                            else (p.x + sizePx * 0.24f - gapPx - bubbleWidthPx).coerceAtLeast(marginPx)
                            val by = (p.y + sizePx * 0.10f).coerceIn(
                                topPx,
                                (bottomPx + sizePx - bubbleHeight).coerceAtLeast(topPx)
                            )
                            IntOffset(bx.roundToInt(), by.roundToInt())
                        }
                    }
            )
        }
    }

    if (askDeferred != null) {
        Dialog(onDismissRequest = { askDeferred?.complete(Unit) }) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainer
            ) {
                Box(Modifier.padding(12.dp)) {
                    if (playback.state.current != null) {
                        CompanionBar(playback = playback, companion = "panda")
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

    val addTo = showPlaylistFor
    if (addTo != null) {
        AddToPlaylistDialog(track = addTo, onDismiss = { showPlaylistFor = null })
    }
}

@Composable
private fun AddToPlaylistDialog(track: Track, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val playlists = remember { ImportedPlaylists.load(context) }
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to playlist") },
        text = {
            Column {
                if (playlists.isEmpty()) {
                    Text(
                        text = "No playlists yet. Type a name and tap Create.",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    for (p in playlists) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    ImportedPlaylists.addTrack(context, p.createdAt, track)
                                    onDismiss()
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.QueueMusic,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.size(8.dp))
                            Text(p.name, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                    Spacer(Modifier.size(8.dp))
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("New playlist") },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val title = name.trim().ifBlank { "New playlist" }
                ImportedPlaylists.add(context, title, listOf(track))
                onDismiss()
            }) { Text("Create") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun PandaActionIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(30.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(17.dp)
        )
    }
}

@Composable
private fun PandaBubble(
    speech: PandaSpeech,
    onDismiss: () -> Unit,
    onPick: (Track) -> Unit,
    onQueue: (Track) -> Unit,
    onPlaylist: (Track) -> Unit,
    onDownload: (Track) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 3.dp
    ) {
        when (speech) {
            is PandaSpeech.Greeting -> {
                Text(
                    text = speech.text,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }
            is PandaSpeech.Ask -> {
                Column(Modifier.padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = speech.title,
                            modifier = Modifier.weight(1f),
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Dismiss",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    Spacer(Modifier.size(2.dp))
                    if (speech.items.isEmpty()) {
                        Text(
                            text = "No songs found. Start some music and try again.",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(end = 6.dp, bottom = 2.dp)
                        )
                    } else {
                        for (track in speech.items) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp, horizontal = 0.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onPick(track) }
                                        .padding(vertical = 2.dp, horizontal = 0.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = track.title,
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val artist = track.artists.joinToString(", ") { it.name }
                                        if (artist.isNotBlank()) {
                                            Text(
                                                text = artist,
                                                fontSize = 10.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    PandaActionIcon(
                                        icon = Icons.Rounded.PlayArrow,
                                        description = "Play now",
                                        onClick = { onPick(track) }
                                    )
                                    PandaActionIcon(
                                        icon = Icons.Rounded.QueueMusic,
                                        description = "Add to queue",
                                        onClick = { onQueue(track) }
                                    )
                                    PandaActionIcon(
                                        icon = Icons.Rounded.PlaylistAdd,
                                        description = "Add to playlist",
                                        onClick = { onPlaylist(track) }
                                    )
                                    if (!LocalLibrary.isLocal(track.id)) {
                                        PandaActionIcon(
                                            icon = Icons.Rounded.Download,
                                            description = "Download",
                                            onClick = { onDownload(track) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun greetingFor(hour: Int): String {
    val options = when (hour) {
        in 5..11 -> listOf(
            "Good morning! Let's start the day with music.",
            "Morning! What do you want to hear first?",
            "Rise and shine! I'm here to help you pick a song.",
            "Good morning! Ready to play some tunes?"
        )
        in 12..16 -> listOf(
            "Good afternoon! Need a song for the day?",
            "Hey! Hope your afternoon sounds good.",
            "Good afternoon! Let's play something nice.",
            "Afternoon vibes! Tap a song and I'll stay close."
        )
        in 17..20 -> listOf(
            "Good evening! Time to relax with music.",
            "Evening! Let's find the right song for tonight.",
            "Good evening! Put on something good.",
            "Hey! Ready for an evening playlist?"
        )
        else -> listOf(
            "Late night vibes? Let's keep it quiet and cozy.",
            "Still up? Here for music whenever you need it.",
            "Good night! A soft song might fit now.",
            "Late night! I'll keep you company."
        )
    }
    return options.random()
}
