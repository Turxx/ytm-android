package com.ytmrs.android.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import com.ytmrs.android.recognition.NoMatchException
import com.ytmrs.android.recognition.RecognitionException
import com.ytmrs.android.recognition.RecognizedSong
import com.ytmrs.android.recognition.SongRecognizer
import com.ytmrs.core.Track
import kotlinx.coroutines.launch

private sealed interface RecognizeState {
    data object Idle : RecognizeState
    data object Listening : RecognizeState
    data object Processing : RecognizeState
    data class Done(val song: RecognizedSong) : RecognizeState
    data class Message(val text: String) : RecognizeState
}

/** Clean dark dialog that listens to nearby music and finds it on YouTube Music. */
@Composable
fun RecognizeDialog(
    onDismiss: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<RecognizeState>(RecognizeState.Idle) }

    fun start() {
        if (state is RecognizeState.Listening || state is RecognizeState.Processing) return
        state = RecognizeState.Listening
        scope.launch {
            try {
                val song = SongRecognizer.recognize(
                    context,
                    onListening = { state = RecognizeState.Listening },
                    onProcessing = { state = RecognizeState.Processing }
                )
                state = RecognizeState.Done(song)
            } catch (_: NoMatchException) {
                state = RecognizeState.Message("No match. Move closer to the music and try again.")
            } catch (e: RecognitionException) {
                state = RecognizeState.Message(e.message ?: "Recognition failed. Try again.")
            } catch (_: Exception) {
                state = RecognizeState.Message("Recognition failed. Try again.")
            }
        }
    }

    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) start()
        else state = RecognizeState.Message("Microphone access is needed to recognize a song.")
    }
    val onTap: () -> Unit = {
        if (SongRecognizer.hasPermission(context)) start()
        else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Color(0xFF161618))
                .padding(horizontal = 24.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Recognize song",
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(18.dp))
            when (val s = state) {
                is RecognizeState.Idle -> {
                    Box(
                        modifier = Modifier
                            .size(88.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .clickable(onClick = onTap),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = "Start listening",
                            tint = Color.White,
                            modifier = Modifier.size(38.dp)
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "Tap to listen to the music around you.",
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center
                    )
                }
                is RecognizeState.Listening -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(44.dp),
                        strokeWidth = 3.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "Listening…",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Hold the phone near the music.",
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )
                }
                is RecognizeState.Processing -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(44.dp),
                        strokeWidth = 3.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "Identifying…",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                is RecognizeState.Done -> {
                    val song = s.song
                    if (!song.coverUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = song.coverUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(112.dp)
                                .clip(RoundedCornerShape(14.dp))
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(112.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0xFF2A2A2E)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Mic,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.6f),
                                modifier = Modifier.size(36.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = song.title,
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                    if (song.artist.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = song.artist,
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 14.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                    Spacer(Modifier.height(18.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val track = song.track
                        if (track != null) {
                            Button(
                                onClick = {
                                    onPlay(listOf(track), 0)
                                    onDismiss()
                                },
                                shape = RoundedCornerShape(50),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = Color.White
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("Play", fontWeight = FontWeight.SemiBold)
                            }
                            Spacer(Modifier.width(10.dp))
                        }
                        TextButton(onClick = onDismiss) {
                            Text("Done", color = Color.White)
                        }
                    }
                }
                is RecognizeState.Message -> {
                    Text(
                        text = s.text,
                        color = Color.White.copy(alpha = 0.86f),
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = onDismiss) {
                            Text("Close", color = Color.White.copy(alpha = 0.8f))
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = onTap,
                            shape = RoundedCornerShape(50),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = Color.White
                            )
                        ) {
                            Text("Try again", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}
