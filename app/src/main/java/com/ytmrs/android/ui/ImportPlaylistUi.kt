package com.ytmrs.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ytmrs.android.playback.PlaybackManager
import com.ytmrs.android.transfer.ImportEntry
import com.ytmrs.android.transfer.ImportedPlaylists
import com.ytmrs.android.transfer.MatchStatus
import com.ytmrs.android.transfer.SpotifyAuth
import com.ytmrs.android.transfer.SpotifyImport
import com.ytmrs.android.transfer.SpotifyPlaylist
import com.ytmrs.core.Track
import kotlinx.coroutines.launch

/**
 * Spotify playlist import: Exportify CSV or a pasted "Artist - Title" list.
 * Songs are matched to YouTube Music and can be fixed by hand.
 */
@Composable
fun PlaylistImportDialog(playback: PlaybackManager, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableIntStateOf(0) }
    var text by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<ImportEntry>>(emptyList()) }
    var matching by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var playlists by remember { mutableStateOf(ImportedPlaylists.load(context)) }
    var fixIndex by remember { mutableIntStateOf(-1) }
    var fixQuery by remember { mutableStateOf("") }
    var fixResults by remember { mutableStateOf<List<Track>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var clientId by remember { mutableStateOf(SpotifyAuth.clientId(context)) }
    var loggedIn by remember { mutableStateOf(SpotifyAuth.isLoggedIn(context)) }
    var loginBusy by remember { mutableStateOf(false) }
    var spotifyReconnect by remember { mutableStateOf(SpotifyAuth.needsReconnect(context)) }
    var spotifyError by remember { mutableStateOf<String?>(null) }
    var spotifyPlaylists by remember { mutableStateOf<List<SpotifyPlaylist>>(emptyList()) }

    LaunchedEffect(loggedIn) {
        if (loggedIn) {
            scope.launch {
                SpotifyAuth.playlists(context)
                    .onSuccess { spotifyPlaylists = it; spotifyError = null; spotifyReconnect = false }
                    .onFailure {
                        spotifyError = it.message
                        if (SpotifyAuth.needsReconnect(context) ||
                            it.message?.contains("Reconnect Spotify", ignoreCase = true) == true
                        ) spotifyReconnect = true
                    }
            }
        }
    }

    val csvPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.onSuccess { data ->
                if (!data.isNullOrBlank()) {
                    text = data
                    if (name.isBlank()) {
                        name = uri.lastPathSegment
                            ?.substringAfterLast('/')
                            ?.substringBeforeLast('.')
                            ?.replace('_', ' ')
                            ?: "Imported playlist"
                    }
                    error = null
                }
            }.onFailure { error = "Could not read the file" }
        }
    }

    fun matchList(parsed: List<ImportEntry>, playlistName: String) {
        if (parsed.isEmpty()) {
            error = "No songs found. Use one \"Artist - Title\" line per song."
            return
        }
        matching = true
        error = null
        progress = "Starting…"
        scope.launch {
            try {
                entries = SpotifyImport.match(parsed) { done, total ->
                    progress = "Matching $done / $total"
                }
                name = playlistName.ifBlank { "Imported playlist" }.take(60)
                step = 1
            } catch (e: Exception) {
                error = e.message ?: "Could not match the songs"
            } finally {
                matching = false
                progress = ""
            }
        }
    }

    fun startMatching() {
        matchList(SpotifyImport.parse(text), name)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import playlist", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (step == 0) {
                    Text(
                        text = "SPOTIFY LOGIN",
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 11.sp,
                        letterSpacing = 1.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Make an app at developer.spotify.com. Add the redirect URI http://127.0.0.1:8765/callback and paste the Client ID here. Login only reads song names. Audio stays on YouTube Music with the same quality and lyrics.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 11.sp
                    )
                    OutlinedTextField(
                        value = clientId,
                        onValueChange = { clientId = it.trim() },
                        label = { Text("Spotify Client ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                SpotifyAuth.setClientId(context, clientId)
                                spotifyError = null
                            },
                            enabled = !loginBusy,
                            modifier = Modifier.weight(1f)
                        ) { Text("Save ID", fontSize = 12.sp) }
                        Button(
                            onClick = {
                                if (loggedIn) {
                                    SpotifyAuth.logout(context)
                                    loggedIn = false
                                    spotifyReconnect = false
                                    spotifyPlaylists = emptyList()
                                    spotifyError = null
                                } else {
                                    SpotifyAuth.setClientId(context, clientId)
                                    loginBusy = true
                                    spotifyError = null
                                    scope.launch {
                                        val res = SpotifyAuth.login(context)
                                        loginBusy = false
                                        res.onSuccess { loggedIn = true; spotifyReconnect = false }
                                            .onFailure {
                                                spotifyError = it.message
                                                if (SpotifyAuth.needsReconnect(context) ||
                                                    it.message?.contains("Reconnect Spotify", ignoreCase = true) == true
                                                ) spotifyReconnect = true
                                            }
                                    }
                                }
                            },
                            enabled = !loginBusy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                if (loginBusy) "Waiting for browser…"
                                else if (loggedIn) "Logout"
                                else if (spotifyReconnect) "Reconnect Spotify"
                                else "Login with Spotify",
                                fontSize = 12.sp
                            )
                        }
                    }
                    spotifyError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, fontSize = 11.sp)
                    }
                    if (loggedIn) {
                        if (spotifyPlaylists.isEmpty()) {
                            Text(
                                text = "Loading your Spotify playlists…",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 11.sp
                            )
                        }
                        for (p in spotifyPlaylists) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        p.name,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        "${p.trackCount} songs" +
                                            if (p.owner.isNotBlank()) " · ${p.owner}" else "",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontSize = 11.sp
                                    )
                                }
                                TextButton(
                                    onClick = {
                                        if (!matching) {
                                            matching = true
                                            error = null
                                            progress = "Reading playlist…"
                                            scope.launch {
                                                try {
                                                    val list = SpotifyAuth.playlistEntries(context, p.id)
                                                        .getOrThrow()
                                                    progress = "Starting…"
                                                    entries = SpotifyImport.match(list) { done, total ->
                                                        progress = "Matching $done / $total"
                                                    }
                                                    name = p.name.take(60)
                                                    step = 1
                                                } catch (e: Exception) {
                                                    error = e.message ?: "Could not read the playlist"
                                                } finally {
                                                    matching = false
                                                    progress = ""
                                                }
                                            }
                                        }
                                    },
                                    enabled = !matching
                                ) { Text("Import", fontSize = 12.sp) }
                            }
                        }
                    }
                    Text(
                        text = "OR IMPORT A CSV OR TEXT LIST",
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 11.sp,
                        letterSpacing = 1.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it.take(60) },
                        label = { Text("Playlist name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        label = { Text("Artist - Title per line, or CSV") },
                        minLines = 4,
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { csvPicker.launch(arrayOf("text/*", "text/csv", "application/csv", "application/vnd.ms-excel")) },
                            enabled = !matching,
                            modifier = Modifier.weight(1f)
                        ) { Text("Choose CSV", fontSize = 13.sp) }
                        Button(
                            onClick = { startMatching() },
                            enabled = text.isNotBlank() && !matching,
                            modifier = Modifier.weight(1f)
                        ) { Text("Match songs", fontSize = 13.sp) }
                    }
                    if (matching) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.width(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(progress, color = MaterialTheme.colorScheme.primary, fontSize = 12.sp)
                        }
                    }
                } else {
                    val matched = entries.count { it.match != null }
                    val uncertain = entries.count { it.match != null && it.status == MatchStatus.UNCERTAIN }
                    Text(
                        text = "${entries.size} songs · $matched found · ${entries.size - matched} not found",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp
                    )
                    Text(
                        text = "Tap a song to search and fix its match.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 11.sp
                    )
                    if (uncertain > 0) {
                        Text(
                            text = "$uncertain need a check",
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    entries.forEachIndexed { i, entry ->
                        val tint = when {
                            entry.match == null -> MaterialTheme.colorScheme.error
                            entry.status == MatchStatus.UNCERTAIN -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    fixIndex = i
                                    fixQuery = listOf(entry.title, entry.artist)
                                        .filter { it.isNotBlank() }
                                        .joinToString(" ")
                                    fixResults = emptyList()
                                }
                                .padding(vertical = 4.dp)
                        ) {
                            Text(
                                text = if (entry.artist.isBlank()) entry.title else "${entry.artist} - ${entry.title}",
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = when {
                                    entry.match == null -> "Not found · tap to search"
                                    entry.status == MatchStatus.UNCERTAIN -> "${entry.match.title} · check this"
                                    else -> "✓ ${entry.match.title}"
                                },
                                color = tint,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { step = 0 },
                            modifier = Modifier.weight(1f)
                        ) { Text("Back", fontSize = 13.sp) }
                        Button(
                            onClick = {
                                val tracks = entries.mapNotNull { it.match }.distinctBy { it.id }
                                if (tracks.isNotEmpty()) {
                                    ImportedPlaylists.add(context, name.ifBlank { "Imported playlist" }, tracks)
                                    playlists = ImportedPlaylists.load(context)
                                    step = 0
                                    text = ""
                                    name = ""
                                    entries = emptyList()
                                }
                            },
                            enabled = matched > 0 && !matching,
                            modifier = Modifier.weight(1f)
                        ) { Text("Create playlist", fontSize = 13.sp) }
                    }
                }

                error?.let {
                    Text(text = it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }

                if (playlists.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "IMPORTED PLAYLISTS",
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 11.sp,
                        letterSpacing = 1.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    for (p in playlists) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(p.name, color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp)
                                Text(
                                    "${p.tracks.size} songs",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 11.sp
                                )
                            }
                            TextButton(onClick = {
                                playback.play(p.tracks, 0)
                                onDismiss()
                            }) { Text("Play") }
                            TextButton(onClick = {
                                ImportedPlaylists.remove(context, p.createdAt)
                                playlists = ImportedPlaylists.load(context)
                            }) { Text("Remove") }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )

    if (fixIndex >= 0) {
        val entry = entries.getOrNull(fixIndex)
        AlertDialog(
            onDismissRequest = { fixIndex = -1 },
            title = { Text("Find the song") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (entry != null) {
                        Text(
                            text = "${entry.artist} - ${entry.title}",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = fixQuery,
                            onValueChange = { fixQuery = it },
                            singleLine = true,
                            label = { Text("Search") },
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(6.dp))
                        TextButton(
                            onClick = {
                                if (fixQuery.isNotBlank() && !searching) {
                                    searching = true
                                    scope.launch {
                                        fixResults = SpotifyImport.searchCandidates(fixQuery.trim())
                                        searching = false
                                    }
                                }
                            },
                            enabled = fixQuery.isNotBlank() && !searching
                        ) { Text("Go") }
                    }
                    if (searching) {
                        CircularProgressIndicator(modifier = Modifier.width(20.dp), strokeWidth = 2.dp)
                    }
                    fixResults.forEach { track ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    entries = entries.toMutableList().also { list ->
                                        list[fixIndex] = list[fixIndex].copy(
                                            match = track,
                                            status = MatchStatus.MATCHED
                                        )
                                    }
                                    fixIndex = -1
                                }
                                .padding(vertical = 4.dp)
                        ) {
                            Text(
                                text = track.title,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = track.artists.joinToString(", ") { it.name },
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { fixIndex = -1 }) { Text("Cancel") }
            }
        )
    }
}

/**
 * Library section for songs from public Spotify playlists. Paste a public
 * playlist link (no Spotify login needed), match the songs on YouTube Music
 * and keep the playlist on the phone.
 */
@Composable
fun SpotifyView(playback: PlaybackManager, onPlay: (List<Track>, Int) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var link by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var playlists by remember { mutableStateOf(ImportedPlaylists.load(context)) }
    var openAt by remember { mutableStateOf<Long?>(null) }

    fun importLink() {
        if (link.isBlank() || busy) return
        busy = true
        error = null
        progress = "Reading playlist…"
        scope.launch {
            try {
                val pub = SpotifyImport.publicPlaylist(link).getOrThrow()
                progress = "Matching 0 / ${pub.entries.size}"
                val matched = SpotifyImport.match(pub.entries) { done, total ->
                    progress = "Matching $done / $total"
                }
                val tracks = matched.mapNotNull { it.match }.distinctBy { it.id }
                if (tracks.isEmpty()) {
                    error = "No songs from this playlist were found on YouTube Music"
                } else {
                    val added = ImportedPlaylists.add(
                        context,
                        pub.name.ifBlank { "Spotify playlist" }.take(60),
                        tracks
                    )
                    playlists = ImportedPlaylists.load(context)
                    openAt = added.createdAt
                    link = ""
                }
            } catch (e: Exception) {
                error = e.message ?: "Could not import this playlist"
            } finally {
                busy = false
                progress = ""
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = "SONGS FROM SPOTIFY",
            color = MaterialTheme.colorScheme.primary,
            fontSize = 11.sp,
            letterSpacing = 1.sp,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Paste a public Spotify playlist link. No Spotify login is needed. Songs are matched on YouTube Music. Up to 100 songs are read.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = link,
            onValueChange = {
                link = it
                error = null
            },
            label = { Text("Spotify playlist link") },
            placeholder = { Text("https://open.spotify.com/playlist/…", fontSize = 12.sp) },
            singleLine = true,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = { importLink() },
                enabled = link.isNotBlank() && !busy
            ) { Text("Import playlist") }
            if (busy) {
                Spacer(Modifier.width(10.dp))
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(progress, color = MaterialTheme.colorScheme.primary, fontSize = 12.sp)
            }
        }
        error?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
        }
        Spacer(Modifier.height(10.dp))
        if (playlists.isEmpty() && !busy) {
            Text(
                text = "No Spotify playlists yet.\nPaste a public playlist link above to add its songs.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                lineHeight = 18.sp
            )
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(playlists, key = { _, p -> p.createdAt }) { _, p ->
                val open = openAt == p.createdAt
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { openAt = if (open) null else p.createdAt }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = p.name,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${p.tracks.size} songs · ${if (open) "tap to hide" else "tap to show"}",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp
                        )
                    }
                    TextButton(onClick = { playback.play(p.tracks, 0) }) { Text("Play") }
                    TextButton(onClick = {
                        ImportedPlaylists.remove(context, p.createdAt)
                        playlists = ImportedPlaylists.load(context)
                        if (open) openAt = null
                    }) { Text("Remove") }
                }
                if (open) {
                    p.tracks.forEachIndexed { i, track ->
                        val songMenu = rememberSongMenuState()
                        Box(Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .songLongPress(songMenu) { onPlay(p.tracks, i) }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ThumbImage(track.thumbs, Modifier.size(40.dp), minPx = 120)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = track.title,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = track.artists.joinToString(", ") { it.name },
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            SongActionMenu(track = track, state = songMenu)
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
            }
        }
    }
}
