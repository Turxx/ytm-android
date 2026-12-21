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
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Shuffle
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
fun CompanionBar(playback: PlaybackManager, modifier: Modifier = Modifier, companion: String = "prax") {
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
                if (companion == "panda") {
                    PandaMascot(
                        pose = if (state.playing) PandaState.WAVING else PandaState.STANDING,
                        modifier = Modifier.size(84.dp),
                        clock = { 0f },
                        cycle = { 0f },
                        hat = true,
                        glasses = false
                    )
                } else {
                    DancingCompanion(
                        playing = state.playing,
                        modifier = Modifier.size(84.dp)
                    )
                }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (companion == "panda") "PANDA" else "PRAX",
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
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CompanionIconButton(
                                icon = Icons.Rounded.QueueMusic,
                                description = "Play next",
                                onClick = { playNext(pick) }
                            )
                            CompanionIconButton(
                                icon = Icons.Rounded.PlayArrow,
                                description = "Play now",
                                onClick = { playNow(pick) }
                            )
                            if (suggestions.size > 1) {
                                CompanionIconButton(
                                    icon = Icons.Rounded.Shuffle,
                                    description = "Another suggestion",
                                    onClick = {
                                        suggestionIndex = (suggestionIndex + 1) % suggestions.size
                                        message = "How about ${suggestions[suggestionIndex].title}?"
                                    }
                                )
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
private fun CompanionIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(36.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp)
        )
    }
}
