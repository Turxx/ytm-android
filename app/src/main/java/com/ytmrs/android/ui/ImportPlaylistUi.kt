package com.ytmrs.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import com.ytmrs.android.transfer.SpotifyImport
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

    fun startMatching() {
        val parsed = SpotifyImport.parse(text)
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
                if (name.isBlank()) name = "Imported playlist"
                step = 1
            } catch (e: Exception) {
                error = e.message ?: "Could not match the songs"
            } finally {
                matching = false
                progress = ""
            }
        }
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
                        text = "Paste an Exportify CSV file or an \"Artist - Title\" list. The app only reads song names. It never plays or downloads Spotify audio.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp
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
