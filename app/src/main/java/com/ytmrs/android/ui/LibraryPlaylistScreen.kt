package com.ytmrs.android.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ytmrs.android.downloads.DownloadManager
import com.ytmrs.android.downloads.DownloadedTrack
import com.ytmrs.android.local.LocalLibrary
import com.ytmrs.android.playback.PlaybackManager
import com.ytmrs.android.transfer.ImportedPlaylists
import com.ytmrs.core.Target
import com.ytmrs.core.Track

/**
 * Own page for a playlist with saved songs (Spotify-imported, local folder
 * or all downloads). Uses the playlist artwork for the page colors.
 */
@Composable
fun LibraryPlaylistScreen(
    ref: LibraryPlaylistRef,
    accountVm: AccountViewModel,
    onBack: () -> Unit,
    onOpen: (Target) -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    catalogVm: LibraryCatalogViewModel = viewModel()
) {
    val context = LocalContext.current
    val playback = remember { PlaybackManager.get(context) }
    val playbackState = playback.state
    val glass = isGlassTheme()
    val catalog by catalogVm.catalog.collectAsState()

    val imported = if (ref.kind == "imported") {
        catalog.imported.firstOrNull { it.createdAt.toString() == ref.key }
    } else null
    val tracks: List<Track> = when (ref.kind) {
        "imported" -> imported?.tracks.orEmpty()
        "folder" -> catalog.localTracks
            .filter { it.folder.ifBlank { "Music" } == ref.key }
            .map { LocalLibrary.toTrack(it) }
        "downloads" -> catalog.downloadTracks
        else -> emptyList()
    }
    val title = when (ref.kind) {
        "imported" -> imported?.name ?: ref.title
        "downloads" -> "All downloads"
        else -> ref.key
    }
    val missing = ref.kind == "imported" && imported == null
    val pageThumbs = remember(tracks) { coverThumbs(tracks) }
    val colors = rememberLibraryColors(pageThumbs)
    var menuOpen by remember { mutableStateOf(false) }

    CompositionLocalProvider(LocalLibraryColors provides colors) {
        Box(Modifier.fillMaxSize()) {
            LibraryBackdrop(colors = colors, pageThumbs = pageThumbs)
            Column(
                Modifier
                    .fillMaxSize()
                    .then(if (glass) Modifier.statusBarsPadding() else Modifier)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 8.dp, end = 8.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Start
                ) {
                    HeaderIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack)
                    Text(
                        text = title,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 4.dp),
                        color = Color.White,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (imported != null) {
                        Box {
                            androidx.compose.material3.IconButton(onClick = { menuOpen = true }) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = "Playlist options",
                                    tint = Color.White
                                )
                            }
                            DropdownMenu(
                                expanded = menuOpen,
                                onDismissRequest = { menuOpen = false },
                                containerColor = if (glass) colors.gradientBottom.copy(alpha = 0.97f)
                                else MaterialTheme.colorScheme.surfaceContainerHigh
                            ) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            "Remove playlist",
                                            color = if (glass) Color.White else MaterialTheme.colorScheme.onSurface
                                        )
                                    },
                                    onClick = {
                                        menuOpen = false
                                        ImportedPlaylists.remove(context, imported.createdAt)
                                        catalogVm.refresh()
                                        onBack()
                                    }
                                )
                            }
                        }
                    }
                }

                if (!missing && tracks.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "${tracks.size} songs",
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                            if (ref.kind == "downloads") {
                                Text(
                                    text = "${formatBytes(catalog.downloadBytes)} used",
                                    color = Color.White.copy(alpha = 0.70f),
                                    fontSize = 12.sp,
                                    maxLines = 1
                                )
                            }
                        }
                        Button(
                            onClick = { onPlay(tracks, 0) },
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.accent,
                                contentColor = colors.onAccent
                            ),
                            modifier = Modifier.height(38.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Play", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .then(
                                    if (glass) Modifier.glassCircle()
                                    else Modifier.background(libraryCardColor(false), RoundedCornerShape(50))
                                )
                                .clickable { onPlay(tracks.shuffled(), 0) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shuffle,
                                contentDescription = "Shuffle",
                                tint = Color.White.copy(alpha = 0.95f),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }

                when {
                    missing -> LibEmptyState(
                        icon = Icons.Rounded.LibraryMusic,
                        title = "This playlist was removed",
                        body = "It is no longer saved on this phone.",
                        actionLabel = "Back",
                        onAction = onBack
                    )
                    tracks.isEmpty() -> LibEmptyState(
                        icon = Icons.Default.MusicNote,
                        title = "No songs in this playlist",
                        body = "Add songs from the Library menus or import another playlist.",
                        actionLabel = "Back",
                        onAction = onBack
                    )
                    else -> {
                        val listState = LibraryScrollMemory.detail("${ref.kind}:${ref.key}")
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(top = 4.dp, bottom = libraryBottomPadding())
                        ) {
                            itemsIndexed(
                                items = tracks,
                                key = { _, t -> "pl-${ref.kind}-${t.id}" },
                                contentType = { _, _ -> "song" }
                            ) { index, track ->
                                LibSongRow(
                                    track = track,
                                    isCurrent = track.id == playbackState.current?.id,
                                    playing = playbackState.playing,
                                    accountVm = accountVm,
                                    source = if (ref.kind == "downloads") LibSource.DOWNLOADED else LibSource.YOUTUBE,
                                    onOpen = onOpen,
                                    onClick = { onPlay(tracks, index) },
                                    showDownloadedTick = DownloadManager.isDownloaded(context, track.id),
                                    onRemoveDownload = if (DownloadManager.isDownloaded(context, track.id)) {
                                        {
                                            DownloadManager.remove(
                                                context,
                                                track.id.removePrefix(DownloadedTrack.PREFIX)
                                            )
                                            catalogVm.refresh()
                                        }
                                    } else null
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Small spinner kept for dialogs. */
@Composable
private fun DialogSpinner() {
    Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
    }
}
