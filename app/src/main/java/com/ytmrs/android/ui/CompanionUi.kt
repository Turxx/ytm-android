package com.ytmrs.android.ui

import android.Manifest
import android.content.pm.PackageManager
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.ui.geometry.Offset as ComposeOffset
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.Dialog
import kotlin.math.roundToInt
import kotlin.random.Random
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.ytmrs.android.CoreClient
import com.ytmrs.android.jam.JamManager
import com.ytmrs.android.playback.Autoplay
import com.ytmrs.android.playback.PlaybackManager
import com.ytmrs.core.SearchFilter
import com.ytmrs.core.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Small companion that dances with the music, suggests the next song and takes
 * a song request by voice or text.
 */
@Composable
fun CompanionBar(playback: PlaybackManager, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val state = playback.state
    val track = state.current ?: return
    val scope = rememberCoroutineScope()

    var message by remember { mutableStateOf("Hey! Let's vibe to this one.") }
    var suggestions by remember { mutableStateOf<List<Track>>(emptyList()) }
    var suggestionIndex by remember { mutableIntStateOf(0) }
    var loadingSuggestions by remember { mutableStateOf(true) }
    var listening by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }

    val greetings = remember {
        listOf(
            "Ooh, this one is a vibe!",
            "Turn it up! I'm dancing.",
            "Great pick! Let's go.",
            "This beat is so good!"
        )
    }

    // New song: greet, then find a fitting next song.
    LaunchedEffect(track.id) {
        suggestions = emptyList()
        suggestionIndex = 0
        loadingSuggestions = true
        listening = false
        message = greetings.random()
        val found = runCatching {
            withContext(Dispatchers.IO) {
                Autoplay.recommend(context.applicationContext, track, state.queue)
            }
        }.getOrDefault(emptyList())
        suggestions = found
        loadingSuggestions = false
        if (found.isNotEmpty()) {
            message = "This one is a vibe! Want ${found.first().title} next?"
        } else {
            message = "This one is a vibe! What should we play next? Ask me with the mic."
        }
    }

    // Search by voice or text and play the best match.
    val runSearch: (String) -> Unit = { raw ->
        val q = raw.trim()
        if (q.isNotEmpty() && !searching) {
            searching = true
            listening = false
            message = "Looking for \"$q\"…"
            scope.launch {
                try {
                    val found = CoreClient.io { search(q, SearchFilter.SONGS) }.tracks.firstOrNull()
                    if (found != null) {
                        if (JamManager.isGuest()) {
                            JamManager.requestAdd(found, next = true)
                            message = "Asked the host to play ${found.title}."
                        } else {
                            playback.playNow(found)
                            message = "Playing ${found.title}!"
                            suggestions = emptyList()
                        }
                    } else {
                        message = "I could not find \"$q\". Try another name."
                    }
                } catch (_: Exception) {
                    message = "Search failed. Check your connection and try again."
                }
                searching = false
            }
        }
    }
    val runSearchState = rememberUpdatedState(runSearch)

    val listener = remember {
        object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                listening = true
                message = "I'm listening…"
            }

            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}

            override fun onEndOfSpeech() {
                listening = false
            }

            override fun onError(error: Int) {
                listening = false
                message = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                        "I didn't catch that. Tap the mic and try again."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                        "I need microphone permission to hear you."
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                        "Voice needs a network connection. You can type the song name."
                    SpeechRecognizer.ERROR_AUDIO ->
                        "I could not record your voice. Try again."
                    else -> "Voice input stopped. Tap the mic to try again."
                }
            }

            override fun onResults(results: Bundle?) {
                listening = false
                val text = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                if (!text.isNullOrBlank()) {
                    runSearchState.value(text)
                } else {
                    message = "I didn't catch that. Tap the mic and try again."
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                if (!text.isNullOrBlank()) message = "I hear: \"$text\""
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        }
    }

    val recognizer = remember {
        runCatching {
            SpeechRecognizer.createSpeechRecognizer(context).also {
                it.setRecognitionListener(listener)
            }
        }.getOrNull()
    }
    DisposableEffect(recognizer) {
        onDispose { runCatching { recognizer?.destroy() } }
    }

    val beginListening: () -> Unit = {
        val r = recognizer
        if (r == null) {
            message = "Voice input is not available on this phone. Type the song name below."
        } else {
            listening = true
            message = "What should we play next?"
            runCatching {
                r.startListening(
                    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(
                            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                        )
                        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                    }
                )
            }.onFailure {
                listening = false
                message = "Voice input is not available on this phone. Type the song name below."
            }
        }
    }

    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            beginListening()
        } else {
            message = "I need microphone permission to hear you. You can type the song name instead."
        }
    }

    val onMic: () -> Unit = {
        if (searching) {
            // Wait for the current search.
        } else if (listening) {
            runCatching { recognizer?.stopListening() }
            listening = false
            message = "Okay, I stopped listening."
        } else if (
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            beginListening()
        } else {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val pick = suggestions.getOrNull(suggestionIndex)
    val artistText = pick?.artists?.joinToString(", ") { it.name }.orEmpty()

    val playNext: (Track) -> Unit = { song ->
        if (JamManager.isGuest()) {
            JamManager.requestAdd(song, next = true)
            message = "Asked the host to add ${song.title} next."
        } else {
            playback.addToQueue(song, next = true)
            message = "Added ${song.title} to play next!"
        }
    }
    val playNow: (Track) -> Unit = { song ->
        if (JamManager.isGuest()) {
            JamManager.requestAdd(song, next = true)
            message = "Asked the host to play ${song.title}."
        } else {
            playback.playNow(song)
            message = "Playing ${song.title}!"
            suggestions = emptyList()
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 2.dp
    ) {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DancingCompanion(
                    playing = state.playing,
                    modifier = Modifier.size(84.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "PRAX",
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                        Spacer(Modifier.weight(1f))
                        if (loadingSuggestions) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(12.dp),
                                strokeWidth = 1.5.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = message,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 13.sp,
                        lineHeight = 17.sp
                    )
                    if (pick != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Next idea: ${pick.title}" +
                                if (artistText.isNotBlank()) " · $artistText" else "",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CompanionButton("Play next") { playNext(pick) }
                            CompanionButton("Play now") { playNow(pick) }
                            if (suggestions.size > 1) {
                                CompanionButton("Another") {
                                    suggestionIndex = (suggestionIndex + 1) % suggestions.size
                                    message = "How about ${suggestions[suggestionIndex].title}?"
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Ask for a song…", fontSize = 13.sp) },
                    textStyle = MaterialTheme.typography.bodyMedium,
                    singleLine = true,
                    shape = RoundedCornerShape(22.dp),
                    enabled = !searching,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        val q = query
                        query = ""
                        runSearch(q)
                    })
                )
                if (searching) {
                    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                } else {
                    IconButton(onClick = onMic) {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = if (listening) "Stop listening" else "Ask for a song by voice",
                            tint = if (listening) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (listening) {
                Text(
                    text = "Listening… speak the song or artist name.",
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(start = 8.dp, bottom = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun CompanionButton(label: String, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Text(label, fontSize = 12.sp)
    }
}

/**
 * Small round companion drawn with Compose. It bobs, sways and waves its arms
 * with a beat while music plays, and sends out a little note.
 */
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

    val ink = Color(0xFF16161A)
    val fur = Color(0xFFF8F8FC)
    val pink = Color(0xFFFF9DB4)
    val noteColor = MaterialTheme.colorScheme.primary
    val amplitude = if (playing) 1f else 0.25f

    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val cx = w * 0.5f
        val bob = bounce * h * 0.06f * amplitude
        val cy = h * 0.50f - bob
        val bodyW = w * 0.56f
        val bodyH = h * 0.54f
        val tilt = sway * 9f * amplitude

        // Soft shadow on the floor.
        drawOval(
            color = Color.Black.copy(alpha = 0.22f),
            topLeft = Offset(cx - bodyW * 0.42f, h * 0.87f),
            size = Size(bodyW * 0.84f, h * 0.07f)
        )

        rotate(degrees = tilt, pivot = Offset(cx, cy + bodyH * 0.55f)) {
            // Panda legs.
            val footW = bodyW * 0.26f
            val footH = h * 0.11f
            drawOval(
                color = ink,
                topLeft = Offset(cx - bodyW * 0.34f, h * 0.78f - bob * 0.4f),
                size = Size(footW, footH)
            )
            drawOval(
                color = ink,
                topLeft = Offset(cx + bodyW * 0.08f, h * 0.78f - bob * 0.4f),
                size = Size(footW, footH)
            )

            // White belly.
            drawOval(
                color = fur,
                topLeft = Offset(cx - bodyW * 0.40f, cy + bodyH * 0.02f),
                size = Size(bodyW * 0.80f, bodyH * 0.78f)
            )

            // Waving black arms.
            val armSwing = wave * 0.36f * amplitude
            val armWidth = bodyW * 0.15f
            drawLine(
                color = ink,
                start = Offset(cx - bodyW * 0.40f, cy + bodyH * 0.12f),
                end = Offset(cx - bodyW * 0.80f, cy - bodyH * (0.02f - armSwing)),
                strokeWidth = armWidth,
                cap = StrokeCap.Round
            )
            drawLine(
                color = ink,
                start = Offset(cx + bodyW * 0.40f, cy + bodyH * 0.12f),
                end = Offset(cx + bodyW * 0.80f, cy - bodyH * (0.02f + armSwing)),
                strokeWidth = armWidth,
                cap = StrokeCap.Round
            )

            // Black ears behind the head.
            val earR = bodyW * 0.19f
            drawCircle(ink, earR, Offset(cx - bodyW * 0.40f, cy - bodyH * 0.46f))
            drawCircle(ink, earR, Offset(cx + bodyW * 0.40f, cy - bodyH * 0.46f))

            // White head.
            val headR = bodyW * 0.54f
            val headCy = cy - bodyH * 0.08f
            drawCircle(fur, headR, Offset(cx, headCy))

            // Black eye patches.
            val patchW = headR * 0.50f
            val patchH = headR * 0.66f
            val eyeY = headCy - headR * 0.04f
            val leftX = cx - headR * 0.36f
            val rightX = cx + headR * 0.36f
            rotate(degrees = 18f, pivot = Offset(leftX, eyeY)) {
                drawOval(
                    color = ink,
                    topLeft = Offset(leftX - patchW * 0.5f, eyeY - patchH * 0.5f),
                    size = Size(patchW, patchH)
                )
            }
            rotate(degrees = -18f, pivot = Offset(rightX, eyeY)) {
                drawOval(
                    color = ink,
                    topLeft = Offset(rightX - patchW * 0.5f, eyeY - patchH * 0.5f),
                    size = Size(patchW, patchH)
                )
            }

            // Eyes with a little shine.
            val eyeR = headR * 0.115f
            val pupilShift = sway * eyeR * 0.35f
            drawCircle(fur, eyeR, Offset(leftX + pupilShift, eyeY))
            drawCircle(fur, eyeR, Offset(rightX + pupilShift, eyeY))
            drawCircle(ink, eyeR * 0.45f, Offset(leftX + pupilShift, eyeY + eyeR * 0.12f))
            drawCircle(ink, eyeR * 0.45f, Offset(rightX + pupilShift, eyeY + eyeR * 0.12f))

            // Nose and smile.
            val noseY = headCy + headR * 0.26f
            drawOval(
                color = ink,
                topLeft = Offset(cx - headR * 0.11f, noseY - headR * 0.07f),
                size = Size(headR * 0.22f, headR * 0.14f)
            )
            val mouthW = headR * 0.42f
            val mouthH = headR * 0.26f
            drawArc(
                color = ink,
                startAngle = 25f,
                sweepAngle = 130f,
                useCenter = false,
                topLeft = Offset(cx - mouthW * 0.5f, noseY + headR * 0.05f),
                size = Size(mouthW, mouthH),
                style = Stroke(width = headR * 0.055f, cap = StrokeCap.Round)
            )

            // Pink cheeks.
            val cheekAlpha = 0.55f * (0.6f + 0.4f * amplitude)
            drawCircle(
                pink.copy(alpha = cheekAlpha),
                headR * 0.13f,
                Offset(cx - headR * 0.56f, headCy + headR * 0.26f)
            )
            drawCircle(
                pink.copy(alpha = cheekAlpha),
                headR * 0.13f,
                Offset(cx + headR * 0.56f, headCy + headR * 0.26f)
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

/**
 * Floating panda companion shown on every screen. It wanders around, dances
 * while music plays, follows your finger when dragged and suggests a song.
 * Tap it to open the request panel (suggestions, voice or text search).
 */
@Composable
fun FloatingPanda(playback: PlaybackManager) {
    val context = LocalContext.current
    val state = playback.state
    var open by remember { mutableStateOf(false) }
    var bubble by remember { mutableStateOf<String?>(null) }

    // Pick a suggestion whenever the song changes, then keep it in the bubble for a while.
    LaunchedEffect(state.current?.id) {
        bubble = null
        val track = state.current
        if (track != null) {
            val found = runCatching {
                withContext(Dispatchers.IO) {
                    Autoplay.recommend(context.applicationContext, track, state.queue)
                }
            }.getOrDefault(emptyList())
            if (found.isNotEmpty()) {
                bubble = "Try: ${found.first().title}"
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val sizeDp = 78.dp
        val sizePx = with(density) { sizeDp.toPx() }
        val maxX = with(density) { (maxWidth - sizeDp).toPx().coerceAtLeast(0f) }
        val maxY = with(density) { (maxHeight - sizeDp - 96.dp).toPx().coerceAtLeast(0f) }
        val position = remember(maxX, maxY) {
            Animatable(ComposeOffset(maxX * 0.82f, maxY * 0.72f), ComposeOffset.VectorConverter)
        }
        val scope = rememberCoroutineScope()

        // Wander to a new spot every few seconds.
        LaunchedEffect(maxX, maxY) {
            while (true) {
                delay(if (state.playing) 4200 else 6500)
                if (!open) {
                    val target = ComposeOffset(
                        Random.nextFloat() * maxX,
                        Random.nextFloat() * maxY
                    )
                    position.animateTo(
                        target,
                        tween(durationMillis = 2200, easing = FastOutSlowInEasing)
                    )
                }
            }
        }

        // Rock the whole panda side to side while the music plays.
        val wobble = rememberInfiniteTransition(label = "pandaFloat")
        val rock by wobble.animateFloat(
            initialValue = -6f,
            targetValue = 6f,
            animationSpec = infiniteRepeatable(
                tween(if (state.playing) 420 else 1800, easing = FastOutSlowInEasing),
                RepeatMode.Reverse
            ),
            label = "rock"
        )
        val hop by wobble.animateFloat(
            initialValue = 0f,
            targetValue = if (state.playing) -10f else -3f,
            animationSpec = infiniteRepeatable(
                tween(if (state.playing) 320 else 1400, easing = FastOutSlowInEasing),
                RepeatMode.Reverse
            ),
            label = "hop"
        )

        Column(
            modifier = Modifier
                .offset { IntOffset(position.value.x.roundToInt(), position.value.y.roundToInt()) }
                .width(sizeDp + 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val text = bubble
            if (text != null && !open) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 3.dp,
                    modifier = Modifier.padding(bottom = 2.dp)
                ) {
                    Text(
                        text = text,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .size(sizeDp)
                    .offset(y = with(density) { hop.dp })
                    .graphicsLayer { rotationZ = rock }
                    .pointerInput(maxX, maxY) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            scope.launch {
                                val nx = (position.value.x + dragAmount.x).coerceIn(0f, maxX)
                                val ny = (position.value.y + dragAmount.y).coerceIn(0f, maxY)
                                position.snapTo(ComposeOffset(nx, ny))
                            }
                        }
                    }
                    .clickable {
                        if (state.current != null) open = true
                    },
                contentAlignment = Alignment.Center
            ) {
                DancingCompanion(playing = state.playing, modifier = Modifier.size(sizeDp))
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
                        CompanionBar(playback = playback)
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

@Preview(showBackground = true, backgroundColor = 0xFF0E0E10)
@Composable
private fun DancingCompanionPreview() {
    MaterialTheme {
        DancingCompanion(playing = true, modifier = Modifier.size(120.dp))
    }
}
