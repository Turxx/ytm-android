package com.ytmrs.android.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.ytmrs.android.local.LocalLibrary
import com.ytmrs.android.local.LocalTrack
import com.ytmrs.android.playback.PlaybackManager
import com.ytmrs.core.Track

private enum class LocalTab(val label: String) {
    SONGS("Songs"),
    ARTISTS("Artists"),
    ALBUMS("Albums"),
    PLAYLISTS("Playlists")
}

@Composable
fun LocalLibraryView(
    playback: PlaybackManager,
    onPlay: (List<Track>, Int) -> Unit
) {
    val context = LocalContext.current
    val items = LocalLibrary.tracks
    val scanning = LocalLibrary.scanning
    val progress = LocalLibrary.progressText
    val message = LocalLibrary.message
    var tab by remember { mutableStateOf(LocalTab.SONGS) }
    var query by remember { mutableStateOf("") }
    var showRationale by remember { mutableStateOf(false) }
    var denied by remember { mutableStateOf(false) }
    var pendingScan by remember { mutableStateOf(false) }

    val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    fun hasAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        denied = !granted
        if (granted) {
            showRationale = false
            if (pendingScan) {
                pendingScan = false
                LocalLibrary.startScan(context)
            }
        }
    }

    val startScan: () -> Unit = {
        if (!LocalLibrary.scanning) {
            if (hasAudioPermission()) {
                denied = false
                LocalLibrary.startScan(context)
            } else {
                pendingScan = true
                showRationale = true
            }
        }
    }

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            LocalLibrary.addTree(context, uri)
            LocalLibrary.startScan(context)
        }
    }

    val musicPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            uris.forEach { uri ->
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
            }
            LocalLibrary.addFiles(context, uris)
            LocalLibrary.startScan(context)
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = startScan,
                enabled = !scanning,
                shape = RoundedCornerShape(24.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text(if (scanning) "Scanning…" else "Scan phone music")
            }
            OutlinedButton(
                onClick = { musicPicker.launch(arrayOf("audio/*")) },
                enabled = !scanning,
                shape = RoundedCornerShape(24.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text("Import music")
            }
            OutlinedButton(
                onClick = { folderPicker.launch(null) },
                enabled = !scanning,
                shape = RoundedCornerShape(24.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text("Add folder")
            }
        }
        if (progress != null) {
            Text(
                text = progress,
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.primary,
                fontSize = 12.sp
            )
        }
        if (message != null) {
            Text(
                text = message,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp
            )
        }
        if (denied) {
            Text(
                text = "Music access is off. Tap Scan phone music to try again.",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                color = MaterialTheme.colorScheme.error,
                fontSize = 12.sp
            )
        }
        if (!scanning && items.isEmpty()) {
            Text(
                text = "No music on this phone yet.\nImport music, add a folder, or scan phone storage.",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(32.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp,
                textAlign = TextAlign.Center
            )
        }
        if (items.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(LocalTab.values().toList()) { t ->
                    val glass = isGlassTheme()
                    FilterChip(
                        selected = tab == t,
                        onClick = { tab = t },
                        label = { Text(t.label) },
                        border = if (glass) null else FilterChipDefaults.filterChipBorder(enabled = true, selected = tab == t),
                        colors = if (glass) {
                            FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                containerColor = LocalAlbumColors.current.surfaceTint.copy(alpha = 0.28f),
                                labelColor = Color.White
                            )
                        } else FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.onBackground,
                            selectedLabelColor = MaterialTheme.colorScheme.background,
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            labelColor = MaterialTheme.colorScheme.onSurface
                        )
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            when (tab) {
                LocalTab.SONGS -> LocalSongs(items, playback, onPlay, query) { query = it }
                LocalTab.ARTISTS -> LocalArtists(items, onPlay)
                LocalTab.ALBUMS -> LocalAlbums(items, onPlay)
                LocalTab.PLAYLISTS -> LocalPlaylists(items, onPlay)
            }
        }
    }

    if (showRationale) {
        AlbumAlertDialog(
            onDismissRequest = {
                showRationale = false
                pendingScan = false
            },
            title = { Text("Allow music access") },
            text = {
                Text("The app needs access to audio files on this phone to scan your music. It does not upload or share your files.")
            },
            confirmButton = {
                TextButton(onClick = { permissionLauncher.launch(permission) }) {
                    Text("Allow")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showRationale = false
                    pendingScan = false
                }) { Text("Not now") }
            }
        )
    }
}

@Composable
private fun LocalSongs(
    items: List<LocalTrack>,
    playback: PlaybackManager,
    onPlay: (List<Track>, Int) -> Unit,
    query: String,
    onQueryChange: (String) -> Unit
) {
    val context = LocalContext.current
    val q = query.trim()
    val shown = remember(items, q) {
        if (q.isBlank()) items else items.filter {
            it.title.contains(q, ignoreCase = true) ||
                it.artist.contains(q, ignoreCase = true) ||
                it.album.contains(q, ignoreCase = true)
        }
    }
    val tracks = remember(shown) { shown.map { LocalLibrary.toTrack(it) } }
    val totalMs = remember(items) { items.sumOf { it.durationMs } }

    LazyColumn(Modifier.fillMaxSize()) {
        item(key = "local-header") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "${items.size} Tracks · ${formatTotalDuration(totalMs / 1000)}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button(
                        onClick = { if (tracks.isNotEmpty()) onPlay(tracks, 0) },
                        enabled = tracks.isNotEmpty(),
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp),
                        shape = RoundedCornerShape(24.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.onBackground,
                            contentColor = MaterialTheme.colorScheme.background
                        )
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Play", fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = { if (tracks.isNotEmpty()) onPlay(tracks.shuffled(), 0) },
                        enabled = tracks.isNotEmpty(),
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp),
                        shape = RoundedCornerShape(24.dp)
                    ) {
                        Icon(Icons.Rounded.Shuffle, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Shuffle", fontWeight = FontWeight.SemiBold)
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Search local songs") },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    shape = RoundedCornerShape(24.dp)
                )
            }
        }
        if (shown.isEmpty()) {
            item(key = "local-empty") {
                Text(
                    text = "No songs match \"$query\"",
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(32.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            itemsIndexed(
                items = shown,
                key = { _, item -> item.key },
                contentType = { _, _ -> "local-song" }
            ) { index, item ->
                val track = tracks[index]
                var menu by remember(item.key) { mutableStateOf(false) }
                val songMenu = rememberSongMenuState()
                val glass = isGlassTheme()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = if (glass) 10.dp else 0.dp, vertical = 3.dp)
                        .then(if (glass) Modifier.glassRow(RoundedCornerShape(18.dp)) else Modifier)
                        .songLongPress(songMenu) { onPlay(tracks, index) }
                        .padding(start = if (glass) 8.dp else 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ThumbImage(track.thumbs, Modifier.size(56.dp), minPx = 120)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = item.title,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = LocalLibrary.detail(item),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = formatMs(item.durationMs),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp
                    )
                    Box {
                        IconButton(onClick = { menu = true }) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "More options for ${item.title}"
                            )
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text("Play next") },
                                onClick = {
                                    menu = false
                                    playback.addToQueue(track, next = true)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Add to queue") },
                                onClick = {
                                    menu = false
                                    playback.addToQueue(track, next = false)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Remove from library") },
                                onClick = {
                                    menu = false
                                    LocalLibrary.remove(context, item)
                                }
                            )
                        }
                        SongActionMenu(track = track, state = songMenu)
                    }
                }
            }
            item(key = "local-bottom") { Spacer(Modifier.height(LocalBottomInset.current + 24.dp)) }
        }
    }
}

@Composable
private fun LocalArtists(items: List<LocalTrack>, onPlay: (List<Track>, Int) -> Unit) {
    val groups = remember(items) {
        items.groupBy { it.artist.ifBlank { "Unknown artist" } }
            .toList()
            .sortedBy { it.first.lowercase() }
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(groups, key = { it.first }, contentType = { "local-artist" }) { (name, songs) ->
            val totalMs = songs.sumOf { it.durationMs }
            val glass = isGlassTheme()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (glass) 10.dp else 0.dp, vertical = 3.dp)
                    .then(if (glass) Modifier.glassRow(RoundedCornerShape(18.dp)) else Modifier)
                    .clickable { onPlay(songs.map { LocalLibrary.toTrack(it) }, 0) }
                    .padding(horizontal = if (glass) 10.dp else 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                InitialAvatar(name = name, modifier = Modifier.size(52.dp), textSize = 20.sp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = name,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${songs.size} songs · ${formatTotalDuration(totalMs / 1000)}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp
                    )
                }
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "Play $name",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        item(key = "local-artists-bottom") { Spacer(Modifier.height(LocalBottomInset.current + 24.dp)) }
    }
}

@Composable
private fun LocalAlbums(items: List<LocalTrack>, onPlay: (List<Track>, Int) -> Unit) {
    val groups = remember(items) {
        items.groupBy { it.album + "\u0000" + it.artist }
            .toList()
            .sortedBy { it.second.first().album.lowercase() }
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        items(groups, key = { it.first }, contentType = { "local-album" }) { (_, songs) ->
            val first = songs.first()
            val track = LocalLibrary.toTrack(first)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onPlay(songs.map { LocalLibrary.toTrack(it) }, 0) }
            ) {
                if (track.thumbs.isNotEmpty()) {
                    ThumbImage(
                        thumbs = track.thumbs,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f),
                        minPx = 240
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .background(
                                MaterialTheme.colorScheme.surfaceVariant,
                                RoundedCornerShape(8.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        InitialAvatar(
                            name = first.album,
                            modifier = Modifier.size(72.dp),
                            textSize = 28.sp
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = first.album,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${first.artist} · ${songs.size} songs",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun LocalPlaylists(items: List<LocalTrack>, onPlay: (List<Track>, Int) -> Unit) {
    val groups = remember(items) {
        items.groupBy { it.folder.ifBlank { "Music" } }
            .toList()
            .sortedBy { it.first.lowercase() }
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(groups, key = { it.first }, contentType = { "local-folder" }) { (name, songs) ->
            val totalMs = songs.sumOf { it.durationMs }
            val glass = isGlassTheme()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (glass) 10.dp else 0.dp, vertical = 3.dp)
                    .then(if (glass) Modifier.glassRow(RoundedCornerShape(18.dp)) else Modifier)
                    .clickable { onPlay(songs.map { LocalLibrary.toTrack(it) }, 0) }
                    .padding(horizontal = if (glass) 10.dp else 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                InitialAvatar(name = name, modifier = Modifier.size(52.dp), textSize = 20.sp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = name,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${songs.size} songs · ${formatTotalDuration(totalMs / 1000)}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp
                    )
                }
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "Play $name",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        item(key = "local-playlists-bottom") { Spacer(Modifier.height(LocalBottomInset.current + 24.dp)) }
    }
}
