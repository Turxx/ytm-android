package com.ytmrs.android.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Indication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.ytmrs.android.downloads.DownloadManager
import com.ytmrs.android.jellyfin.JellyfinStore
import com.ytmrs.android.local.LocalLibrary
import com.ytmrs.android.playback.PlaybackManager
import com.ytmrs.core.Track

/** State of the long-press song menu and its Add to playlist dialog. */
@Stable
class SongMenuState {
    var menuOpen by mutableStateOf(false)
    var playlistOpen by mutableStateOf(false)
}

@Composable
fun rememberSongMenuState(): SongMenuState = remember { SongMenuState() }

/** Tap plays the song. Long press opens the song menu. */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.songLongPress(
    state: SongMenuState,
    onClick: () -> Unit
): Modifier = combinedClickable(
    onClick = onClick,
    onLongClick = { state.menuOpen = true }
)

/** Same as [songLongPress], with the row's own pressed interaction. */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.songLongPress(
    state: SongMenuState,
    interactionSource: MutableInteractionSource,
    indication: Indication?,
    onClick: () -> Unit
): Modifier = combinedClickable(
    interactionSource = interactionSource,
    indication = indication,
    onClick = onClick,
    onLongClick = { state.menuOpen = true }
)

/**
 * Long-press menu for a song: Add to queue, Download and Add to playlist.
 * [onSelect] adds a Select item for the library multi-select mode.
 */
@Composable
fun SongActionMenu(
    track: Track,
    state: SongMenuState,
    onSelect: (() -> Unit)? = null,
    containerColor: Color? = null
) {
    val context = LocalContext.current
    val playback = remember { PlaybackManager.get(context) }
    val glass = isGlassTheme()
    val itemText = if (glass) Color.White else MaterialTheme.colorScheme.onSurface
    val container = containerColor ?: MaterialTheme.colorScheme.surfaceContainerHigh
    DropdownMenu(
        expanded = state.menuOpen,
        onDismissRequest = { state.menuOpen = false },
        containerColor = container
    ) {
        DropdownMenuItem(
            text = { Text("Add to queue", color = itemText) },
            onClick = {
                state.menuOpen = false
                addToQueueOrAsk(playback, track, next = false)
            }
        )
        DropdownMenuItem(
            text = { Text("Download", color = itemText) },
            onClick = {
                state.menuOpen = false
                if (!LocalLibrary.isLocal(track.id) && !JellyfinStore.isJellyfin(track.id)) {
                    DownloadManager.download(context.applicationContext, track)
                }
            }
        )
        DropdownMenuItem(
            text = { Text("Add to playlist", color = itemText) },
            onClick = {
                state.menuOpen = false
                state.playlistOpen = true
            }
        )
        if (onSelect != null) {
            DropdownMenuItem(
                text = { Text("Select", color = itemText) },
                onClick = {
                    state.menuOpen = false
                    onSelect()
                }
            )
        }
    }
    if (state.playlistOpen) {
        AddToPlaylistDialog(track = track, onDismiss = { state.playlistOpen = false })
    }
}
