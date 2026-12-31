package com.ytmrs.android.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ytmrs.android.jellyfin.JellyfinStore
import com.ytmrs.android.playback.PlaybackManager
import com.ytmrs.core.Track
import kotlinx.coroutines.launch

/**
 * Jellyfin login and song list. Songs play through the same PlaybackManager
 * queue, progress bar, lyrics and output sheet as YouTube Music songs.
 */
@Composable
fun JellyfinScreen(playback: PlaybackManager, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loggedIn by remember { mutableStateOf(JellyfinStore.isLoggedIn(context)) }
    var server by remember { mutableStateOf(JellyfinStore.serverUrl(context)) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var loadingSongs by remember { mutableStateOf(false) }
    var songs by remember { mutableStateOf<List<Track>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }

    fun loadSongs() {
        if (loadingSongs) return
        loadingSongs = true
        error = null
        scope.launch {
            JellyfinStore.songs(context)
                .onSuccess { songs = it }
                .onFailure { error = it.message ?: "Could not load Jellyfin songs" }
            loadingSongs = false
        }
    }

    LaunchedEffect(loggedIn) {
        if (loggedIn) loadSongs()
    }

    Column(Modifier.fillMaxSize()) {
        SettingsPageHeader("Jellyfin", onBack)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!loggedIn) {
                Text(
                    text = "Connect your Jellyfin server. Songs from your music libraries play through the same player, queue and output controls as YouTube Music.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
                OutlinedTextField(
                    value = server,
                    onValueChange = { server = it; error = null },
                    label = { Text("Server address") },
                    placeholder = { Text("http://192.168.1.10:8096", fontSize = 12.sp) },
                    singleLine = true,
                    enabled = !busy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it; error = null },
                    label = { Text("Username") },
                    singleLine = true,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it; error = null },
                    label = { Text("Password") },
                    singleLine = true,
                    enabled = !busy,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        busy = true
                        error = null
                        scope.launch {
                            val res = JellyfinStore.login(context, server, username, password)
                            busy = false
                            res.onSuccess {
                                loggedIn = true
                                server = JellyfinStore.serverUrl(context)
                                password = ""
                            }.onFailure { error = it.message }
                        }
                    },
                    enabled = !busy && server.isNotBlank() && username.isNotBlank(),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Signing in…")
                    } else {
                        Text("Connect to Jellyfin", fontWeight = FontWeight.SemiBold)
                    }
                }
                Text(
                    text = "The server address must be reachable from this phone. Use http:// for local servers.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = JellyfinStore.userName(context).ifBlank { "Jellyfin user" },
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = JellyfinStore.serverLabel(context),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(onClick = {
                        JellyfinStore.logout(context)
                        loggedIn = false
                        songs = emptyList()
                        error = null
                        username = ""
                        password = ""
                    }) { Text("Logout") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = {
                            if (songs.isNotEmpty()) playback.play(songs, 0, "Jellyfin")
                        },
                        enabled = songs.isNotEmpty(),
                        shape = RoundedCornerShape(16.dp)
                    ) { Text("Play all", fontWeight = FontWeight.SemiBold) }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = { loadSongs() },
                        enabled = !loadingSongs,
                        shape = RoundedCornerShape(16.dp)
                    ) { Text("Refresh") }
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = if (songs.isNotEmpty()) "${songs.size} songs" else "",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp
                    )
                }
                if (loadingSongs) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Loading songs…",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 13.sp
                        )
                    }
                } else if (songs.isEmpty() && error == null) {
                    Text(
                        text = "No songs found in your Jellyfin music libraries.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp
                    )
                }
                if (songs.isNotEmpty()) {
                    LazyColumn(Modifier.fillMaxSize()) {
                        itemsIndexed(songs, key = { _, t -> t.id }) { i, track ->
                            val glass = isGlassTheme()
                            val songMenu = rememberSongMenuState()
                            Box(Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = if (glass) 10.dp else 0.dp, vertical = 3.dp)
                                        .then(if (glass) Modifier.glassRow(RoundedCornerShape(18.dp)) else Modifier)
                                        .songLongPress(songMenu) { playback.play(songs, i, "Jellyfin") }
                                        .padding(horizontal = if (glass) 10.dp else 16.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    ThumbImage(track.thumbs, Modifier.size(46.dp), minPx = 120)
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = track.title,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = track.artists.joinToString(", ") { it.name },
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                SongActionMenu(track = track, state = songMenu)
                            }
                        }
                    }
                }
            }
            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
            }
        }
    }
}
