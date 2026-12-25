package com.ytmrs.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
 * One import screen with three tabs: Spotify link, CSV file and paste list.
 * Opened from Settings and from the Library "+" sheet. Shows matching progress
 * and the unmatched songs.
 */
@Composable
fun ImportPlaylistScreen(
    playback: PlaybackManager,
    onBack: () -> Unit,
    initialSpotifyPlaylist: SpotifyPlaylist? = null,
    onPlaylistSaved: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val neutralButtonColors = ButtonDefaults.outlinedButtonColors(
        contentColor = MaterialTheme.colorScheme.onSurface
    )
    val neutralTextColors = ButtonDefaults.textButtonColors(
        contentColor = MaterialTheme.colorScheme.onSurface
    )
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf("Spotify link", "CSV file", "Paste list")

    var name by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<ImportEntry>>(emptyList()) }
    var matching by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var savedMessage by remember { mutableStateOf<String?>(null) }
    var playlists by remember { mutableStateOf(ImportedPlaylists.load(context)) }

    // Fix-match dialog state.
    var fixIndex by remember { mutableIntStateOf(-1) }
    var fixQuery by remember { mutableStateOf("") }
    var fixResults by remember { mutableStateOf<List<Track>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }

    // Spotify states.
    var link by remember { mutableStateOf("") }
    var spotifyBusy by remember { mutableStateOf(false) }
    var spotifyProgress by remember { mutableStateOf("") }
    var spotifyError by remember { mutableStateOf<String?>(null) }
    var loggedIn by remember { mutableStateOf(SpotifyAuth.isLoggedIn(context)) }
    var clientId by remember { mutableStateOf(SpotifyAuth.clientId(context)) }
    var loginBusy by remember { mutableStateOf(false) }
    var spotifyReconnect by remember { mutableStateOf(SpotifyAuth.needsReconnect(context)) }
    var spotifyMessage by remember { mutableStateOf<String?>(null) }
    var spotifyPlaylists by remember { mutableStateOf<List<SpotifyPlaylist>>(emptyList()) }

    // CSV states.
    var csvText by remember { mutableStateOf("") }
    var csvFileName by remember { mutableStateOf("") }

    // Paste states.
    var pasteText by remember { mutableStateOf("") }

    LaunchedEffect(loggedIn) {
        if (loggedIn) {
            scope.launch {
                SpotifyAuth.playlists(context)
                    .onSuccess { spotifyPlaylists = it; spotifyMessage = null; spotifyReconnect = false }
                    .onFailure {
                        spotifyMessage = it.message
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
                    csvText = data
                    csvFileName = uri.lastPathSegment
                        ?.substringAfterLast('/')
                        ?.substringBeforeLast('.')
                        ?.replace('_', ' ')
                        ?: "Imported playlist"
                    if (name.isBlank()) name = csvFileName.take(60)
                    error = null
                } else {
                    error = "The selected file is empty"
                }
            }.onFailure { error = "Could not read the file" }
        }
    }

    fun matchEntries(parsed: List<ImportEntry>, playlistName: String) {
        if (parsed.isEmpty()) {
            error = "No songs found. Use one \"Artist - Title\" line per song."
            return
        }
        matching = true
        error = null
        savedMessage = null
        progress = "Starting…"
        scope.launch {
            try {
                entries = SpotifyImport.match(parsed) { done, total ->
                    progress = "Matching $done / $total"
                }
                name = playlistName.ifBlank { "Imported playlist" }.take(60)
            } catch (e: Exception) {
                error = e.message ?: "Could not match the songs"
            } finally {
                matching = false
                progress = ""
            }
        }
    }

    fun importSpotifyLink() {
        if (link.isBlank() || spotifyBusy) return
        spotifyBusy = true
        spotifyError = null
        spotifyProgress = "Reading playlist…"
        scope.launch {
            try {
                val pub = SpotifyImport.publicPlaylist(link).getOrThrow()
                spotifyProgress = "Matching 0 / ${pub.entries.size}"
                val matched = SpotifyImport.match(pub.entries) { done, total ->
                    spotifyProgress = "Matching $done / $total"
                }
                entries = matched
                name = pub.name.ifBlank { "Spotify playlist" }.take(60)
                link = ""
                savedMessage = null
            } catch (e: Exception) {
                spotifyError = e.message ?: "Could not import this playlist"
            } finally {
                spotifyBusy = false
                spotifyProgress = ""
            }
        }
    }

    fun importSpotifyPlaylist(p: SpotifyPlaylist) {
        if (spotifyBusy) return
        spotifyBusy = true
        spotifyError = null
        spotifyProgress = "Reading playlist…"
        scope.launch {
            try {
                val list = SpotifyAuth.playlistEntries(context, p.id).getOrThrow()
                spotifyProgress = "Matching 0 / ${list.size}"
                val matched = SpotifyImport.match(list) { done, total ->
                    spotifyProgress = "Matching $done / $total"
                }
                entries = matched
                name = p.name.take(60)
                savedMessage = null
            } catch (e: Exception) {
                spotifyError = e.message ?: "Could not read the playlist"
            } finally {
                spotifyBusy = false
                spotifyProgress = ""
            }
        }
    }

    fun savePlaylist() {
        val tracks = entries.mapNotNull { it.match }.distinctBy { it.id }
        if (tracks.isEmpty()) return
        ImportedPlaylists.add(context, name.ifBlank { "Imported playlist" }, tracks)
        playlists = ImportedPlaylists.load(context)
        val count = tracks.size
        entries = emptyList()
        name = ""
        csvText = ""
        pasteText = ""
        savedMessage = "Saved $count songs. Find them in Library > Songs from Spotify."
        onPlaylistSaved?.invoke()
    }

    LaunchedEffect(initialSpotifyPlaylist?.id) {
        val p = initialSpotifyPlaylist ?: return@LaunchedEffect
        importSpotifyPlaylist(p)
    }

    Column(Modifier.fillMaxSize()) {
        SettingsPageHeader("Import playlist", onBack)
        TabRow(
            selectedTabIndex = tab,
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
            indicator = { positions ->
                TabRowDefaults.SecondaryIndicator(
                    modifier = Modifier.tabIndicatorOffset(positions[tab]),
                    color = MaterialTheme.colorScheme.primary
                )
            },
            divider = {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        ) {
            tabs.forEachIndexed { index, label ->
                Tab(
                    selected = tab == index,
                    onClick = {
                        tab = index
                        error = null
                    },
                    text = {
                        Text(
                            text = label,
                            fontSize = 13.sp,
                            fontWeight = if (tab == index) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1
                        )
                    }
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = LocalBottomInset.current + 16.dp)
        ) {
            Spacer(Modifier.height(10.dp))
            when (tab) {
                0 -> {
                    Text(
                        text = "Paste a public Spotify playlist link. No Spotify login is needed. Songs are matched on YouTube Music. Up to 100 songs are read.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = link,
                        onValueChange = {
                            link = it
                            spotifyError = null
                        },
                        label = { Text("Spotify playlist link") },
                        placeholder = { Text("https://open.spotify.com/playlist/…", fontSize = 12.sp) },
                        singleLine = true,
                        enabled = !spotifyBusy,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            onClick = { importSpotifyLink() },
                            enabled = link.isNotBlank() && !spotifyBusy,
                            colors = neutralButtonColors
                        ) { Text("Import link") }
                        if (spotifyBusy) {
                            Spacer(Modifier.width(10.dp))
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(spotifyProgress, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                        }
                    }
                    spotifyError?.let {
                        Spacer(Modifier.height(6.dp))
                        Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                    }
                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Your Spotify playlists",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (!loggedIn) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Make a free app at developer.spotify.com with redirect URI http://127.0.0.1:8765/callback, then paste its Client ID here.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = clientId,
                            onValueChange = { clientId = it.trim() },
                            label = { Text("Spotify Client ID") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                    Row(
                        modifier = Modifier.padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                if (loggedIn) {
                                    SpotifyAuth.logout(context)
                                    loggedIn = false
                                    spotifyReconnect = false
                                    spotifyPlaylists = emptyList()
                                } else {
                                    SpotifyAuth.setClientId(context, clientId)
                                    loginBusy = true
                                    spotifyMessage = null
                                    scope.launch {
                                        val res = SpotifyAuth.login(context)
                                        loginBusy = false
                                        res.onSuccess { loggedIn = true; spotifyReconnect = false }
                                            .onFailure {
                                                spotifyMessage = it.message
                                                if (SpotifyAuth.needsReconnect(context) ||
                                                    it.message?.contains("Reconnect Spotify", ignoreCase = true) == true
                                                ) spotifyReconnect = true
                                            }
                                    }
                                }
                            },
                            enabled = !loginBusy,
                            colors = neutralButtonColors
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
                    spotifyMessage?.let {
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
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        p.name,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontSize = 14.sp,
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
                                    onClick = { importSpotifyPlaylist(p) },
                                    enabled = !spotifyBusy
                                ) { Text("Import", fontSize = 12.sp) }
                            }
                        }
                    }
                }
                1 -> {
                    Text(
                        text = "Choose an Exportify CSV file. Songs are matched on YouTube Music.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            csvPicker.launch(
                                arrayOf("text/*", "text/csv", "application/csv", "application/vnd.ms-excel")
                            )
                        },
                        enabled = !matching,
                        colors = neutralButtonColors
                    ) { Text(if (csvText.isBlank()) "Choose CSV file" else "Choose another file") }
                    if (csvText.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "${csvFileName.ifBlank { "CSV file" }} · ${csvText.lines().count { it.isNotBlank() }} lines",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it.take(60) },
                        label = { Text("Playlist name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { matchEntries(SpotifyImport.parse(csvText), name) },
                        enabled = csvText.isNotBlank() && !matching,
                        colors = neutralButtonColors
                    ) { Text("Match songs") }
                }
                else -> {
                    Text(
                        text = "Paste one \"Artist - Title\" line per song. Songs are matched on YouTube Music.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it.take(60) },
                        label = { Text("Playlist name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = pasteText,
                        onValueChange = { pasteText = it },
                        label = { Text("Artist - Title per line") },
                        minLines = 5,
                        maxLines = 10,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { matchEntries(SpotifyImport.parse(pasteText), name) },
                        enabled = pasteText.isNotBlank() && !matching,
                        colors = neutralButtonColors
                    ) { Text("Match songs") }
                }
            }

            error?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
            }

            if (matching) {
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(4.dp))
                Text(progress, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            }

            savedMessage?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            }

            if (entries.isNotEmpty() && !matching) {
                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(Modifier.height(8.dp))
                val matched = entries.count { it.match != null }
                val unmatched = entries.count { it.match == null }
                val uncertain = entries.count { it.match != null && it.status == MatchStatus.UNCERTAIN }
                Text(
                    text = "Matching result",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${entries.size} songs · $matched found · $unmatched not found" +
                        if (uncertain > 0) " · $uncertain to check" else "",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 13.sp
                )
                Text(
                    text = "Tap a song to search and fix its match.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp
                )
                if (unmatched > 0) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Unmatched songs",
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    entries.forEachIndexed { i, entry ->
                        if (entry.match == null) {
                            EntryRow(entry, i) {
                                fixIndex = i
                                fixQuery = listOf(entry.title, entry.artist)
                                    .filter { it.isNotBlank() }
                                    .joinToString(" ")
                                fixResults = emptyList()
                            }
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                for ((i, entry) in entries.withIndex()) {
                    if (entry.match != null) {
                        EntryRow(entry, i) {
                            fixIndex = i
                            fixQuery = listOf(entry.title, entry.artist)
                                .filter { it.isNotBlank() }
                                .joinToString(" ")
                            fixResults = emptyList()
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { savePlaylist() },
                        enabled = matched > 0,
                        colors = neutralButtonColors
                    ) { Text("Create playlist") }
                    TextButton(
                        onClick = {
                            entries = emptyList()
                            error = null
                        },
                        colors = neutralTextColors
                    ) { Text("Cancel") }
                }
            }

            if (playlists.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Imported playlists",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                for (p in playlists) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                p.name,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${p.tracks.size} songs",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 11.sp
                            )
                        }
                        TextButton(onClick = { playback.play(p.tracks, 0) }) {
                            Text("Play", fontSize = 12.sp)
                        }
                        TextButton(onClick = {
                            ImportedPlaylists.remove(context, p.createdAt)
                            playlists = ImportedPlaylists.load(context)
                        }) { Text("Remove", fontSize = 12.sp) }
                    }
                }
            }
            Spacer(Modifier.height(32.dp))
        }
    }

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
                            text = if (entry.artist.isBlank()) entry.title
                            else "${entry.artist} - ${entry.title}",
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
                                        fixResults = runCatching {
                                            SpotifyImport.searchCandidates(fixQuery.trim())
                                        }.getOrDefault(emptyList())
                                        searching = false
                                    }
                                }
                            },
                            enabled = fixQuery.isNotBlank() && !searching
                        ) { Text("Go") }
                    }
                    if (searching) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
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

@Composable
private fun EntryRow(entry: ImportEntry, index: Int, onClick: () -> Unit) {
    val tint = when {
        entry.match == null -> MaterialTheme.colorScheme.error
        entry.status == MatchStatus.UNCERTAIN -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val glass = isGlassTheme()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = if (glass) 10.dp else 0.dp, vertical = if (glass) 3.dp else 0.dp)
            .then(if (glass) Modifier.glassRow(RoundedCornerShape(16.dp)) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = if (glass) 10.dp else 0.dp, vertical = 7.dp)
    ) {
        Text(
            text = if (entry.artist.isBlank()) entry.title else "${entry.artist} - ${entry.title}",
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 13.sp,
            lineHeight = 17.sp,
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
            lineHeight = 15.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
