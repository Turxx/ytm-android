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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ytmrs.android.downloads.DownloadManager
import com.ytmrs.android.playback.PlaybackManager
import com.ytmrs.android.transfer.ImportedPlaylists
import com.ytmrs.core.Track

/** The Downloads section of the Library: songs, artists, albums and playlists. */
@Composable
fun DownloadsView(playback: PlaybackManager, onPlay: (List<Track>, Int) -> Unit) {
    val context = LocalContext.current
    val items by DownloadManager.items.collectAsState()
    val progress by DownloadManager.progress.collectAsState()
    var tab by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    val tabs = listOf("Songs", "Artists", "Albums", "Playlists")
    val all = items.map { it.track }
    val q = query.trim().lowercase()
    val shown = remember(items, query) {
        if (q.isBlank()) all else all.filter { t ->
            t.title.lowercase().contains(q) ||
                t.artists.any { it.name.lowercase().contains(q) } ||
                (t.album?.name ?: "").lowercase().contains(q)
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "${items.size} downloaded",
                    color = MaterialTheme.colorScheme.onBackground,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                val totalMs = items.sumOf { (it.track.duration ?: 0u).toLong() * 1000L }
                Text(
                    text = formatMs(totalMs),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp
                )
            }
            HeaderIconButton(
                icon = Icons.Rounded.PlayArrow,
                description = "Play downloads",
                onClick = { if (shown.isNotEmpty()) onPlay(shown, 0) },
                enabled = shown.isNotEmpty()
            )
            HeaderIconButton(
                icon = Icons.Rounded.Shuffle,
                description = "Shuffle downloads",
                onClick = { if (shown.isNotEmpty()) onPlay(shown.shuffled(), 0) },
                enabled = shown.isNotEmpty()
            )
        }
        if (progress.isNotEmpty()) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Downloading ${progress.values.first()}%",
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 12.sp
                )
            }
        }
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            tabs.forEachIndexed { i, label ->
                FilterChip(
                    selected = tab == i,
                    onClick = { tab = i },
                    label = { Text(label, fontSize = 12.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.onBackground,
                        selectedLabelColor = MaterialTheme.colorScheme.background,
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        labelColor = MaterialTheme.colorScheme.onSurface
                    )
                )
            }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            label = { Text("Search downloads") },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        )
        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "No downloads yet.\nTap the download icon on Now Playing.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp
                )
            }
            return
        }
        when (tab) {
            0 -> LazyColumn(Modifier.fillMaxSize()) {
                items(shown) { track ->
                    val entry = items.firstOrNull { it.track.id == track.id }
                    val detail = listOfNotNull(
                        entry?.track?.artists?.joinToString(", ") { it.name }?.takeIf { it.isNotBlank() },
                        entry?.codec?.takeIf { it.isNotBlank() },
                        entry?.bitrate?.takeIf { it > 0 }?.let { "${it / 1000} kbps" },
                        "Saved lyrics"
                    ).joinToString(" · ")
                    DownloadRow(
                        track = track,
                        detail = detail,
                        onClick = { onPlay(shown, shown.indexOf(track)) },
                        onRemove = { DownloadManager.remove(context, track.id) }
                    )
                }
                item { Spacer(Modifier.height(LocalBottomInset.current + 12.dp)) }
            }
            1 -> {
                val groups = shown
                    .groupBy { it.artists.firstOrNull()?.name?.takeIf { n -> n.isNotBlank() } ?: "Unknown artist" }
                    .toList()
                    .sortedBy { it.first.lowercase() }
                GroupList(groups, "songs", onPlay)
            }
            2 -> {
                val groups = shown
                    .groupBy { it.album?.name?.takeIf { n -> n.isNotBlank() } ?: "Unknown album" }
                    .toList()
                    .sortedBy { it.first.lowercase() }
                GroupList(groups, "songs", onPlay)
            }
            else -> {
                val playlists = mutableListOf<Pair<String, List<Track>>>()
                if (all.isNotEmpty()) playlists.add("All downloads" to all)
                for (p in ImportedPlaylists.load(context)) {
                    val ids = p.tracks.map { it.id.removePrefix("dl:") }.toSet()
                    val dl = all.filter { it.id.removePrefix("dl:") in ids }
                    if (dl.isNotEmpty()) playlists.add(p.name to dl)
                }
                val filtered = if (q.isBlank()) playlists else playlists.filter { it.first.lowercase().contains(q) }
                LazyColumn(Modifier.fillMaxSize()) {
                    items(filtered) { (name, list) ->
                        val glass = isGlassTheme()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = if (glass) 10.dp else 0.dp, vertical = 3.dp)
                                .then(if (glass) Modifier.glassRow(RoundedCornerShape(18.dp)) else Modifier)
                                .clickable { onPlay(list, 0) }
                                .padding(horizontal = if (glass) 10.dp else 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ThumbImage(list.firstOrNull()?.thumbs ?: emptyList(), Modifier.size(48.dp), minPx = 120)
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
                                    text = "${list.size} songs · tap to play",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                    item { Spacer(Modifier.height(LocalBottomInset.current + 12.dp)) }
                }
            }
        }
    }
}

@Composable
private fun GroupList(
    groups: List<Pair<String, List<Track>>>,
    unit: String,
    onPlay: (List<Track>, Int) -> Unit
) {
    LazyColumn(Modifier.fillMaxSize()) {
        items(groups) { (name, list) ->
            val glass = isGlassTheme()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (glass) 10.dp else 0.dp, vertical = 3.dp)
                    .then(if (glass) Modifier.glassRow(RoundedCornerShape(18.dp)) else Modifier)
                    .clickable { onPlay(list, 0) }
                    .padding(horizontal = if (glass) 10.dp else 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ThumbImage(list.firstOrNull()?.thumbs ?: emptyList(), Modifier.size(48.dp), minPx = 120)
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
                        text = "${list.size} $unit · tap to play",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp
                    )
                }
            }
        }
        item { Spacer(Modifier.height(LocalBottomInset.current + 12.dp)) }
    }
}

@Composable
private fun DownloadRow(
    track: Track,
    detail: String,
    onClick: () -> Unit,
    onRemove: () -> Unit
) {
    val glass = isGlassTheme()
    val songMenu = rememberSongMenuState()
    Box(Modifier.fillMaxWidth()) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = if (glass) 10.dp else 0.dp, vertical = 3.dp)
            .then(if (glass) Modifier.glassRow(RoundedCornerShape(18.dp)) else Modifier)
            .songLongPress(songMenu, onClick)
            .padding(start = if (glass) 10.dp else 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ThumbImage(track.thumbs, Modifier.size(48.dp), minPx = 120)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = track.title,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (detail.isNotBlank()) {
                Text(
                    text = detail,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        IconButton(onClick = onRemove) {
            Icon(
                Icons.Rounded.Delete,
                contentDescription = "Remove download",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    SongActionMenu(track = track, state = songMenu)
    }
}
