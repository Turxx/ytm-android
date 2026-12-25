package com.ytmrs.android.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ytmrs.android.lyrics.LockLyricsActivity
import com.ytmrs.android.playback.PlaybackManager
import com.ytmrs.core.Track

/** Open state of the mini player panels. Rendered in the main window, not a Dialog. */
class MiniSheetState {
    var queueOpen by mutableStateOf(false)
    var volumeOpen by mutableStateOf(false)

    fun closeAll() {
        queueOpen = false
        volumeOpen = false
    }
}

val LocalMiniSheets = compositionLocalOf<MiniSheetState?> { null }

fun formatMs(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

private fun trackArtists(track: Track): String =
    track.artists.joinToString(", ") { it.name }

/** Artist names on Now Playing. Each name with an id opens that artist page. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ArtistLinks(track: Track, onOpenArtist: (String) -> Unit) {
    if (track.artists.isEmpty()) {
        val names = trackArtists(track)
        if (names.isNotBlank()) {
            Text(
                text = names,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        return
    }
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        track.artists.forEachIndexed { index, artist ->
            val id = artist.id
            if (!id.isNullOrBlank()) {
                Text(
                    text = artist.name,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClickLabel = "Open artist ${artist.name}") { onOpenArtist(id) }
                        .semantics { contentDescription = "Open artist ${artist.name}" }
                        .padding(horizontal = 4.dp, vertical = 10.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Text(
                    text = artist.name,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 10.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (index < track.artists.lastIndex) {
                Text(
                    text = "·",
                    modifier = Modifier.padding(vertical = 10.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 15.sp
                )
            }
        }
    }
}

/** A compact bar above the bottom navigation. Same bar in both themes. */
@Composable
fun MiniPlayer(playback: PlaybackManager, onExpand: () -> Unit) {
    val state = playback.state
    val track = state.current ?: return
    val duration = state.durationMs.coerceAtLeast(1L)
    val progress = (state.positionMs.toFloat() / duration).coerceIn(0f, 1f)
    GlassMiniPlayer(playback, track, progress, onExpand)
}

/** Glass mini player: one wide capsule with inner glass chip. */
@Composable
private fun GlassMiniPlayer(
    playback: PlaybackManager,
    track: Track,
    progress: Float,
    onExpand: () -> Unit
) {
    val context = LocalContext.current
    val state = playback.state
    val shape = RoundedCornerShape(26.dp)
    val sheets = LocalMiniSheets.current
    var menuOpen by remember { mutableStateOf(false) }
    val openLyrics: () -> Unit = { LockLyricsActivity.start(context) }
    val openQueue: () -> Unit = { sheets?.queueOpen = true }

    // Compact capsule like the reference: controls, inner chip, lyrics and queue.
    val glass = isGlassTheme()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (glass) Modifier
                    .glassSurface(shape, strong = true, radius = 26.dp)
                else Modifier
            )
            .padding(horizontal = 5.dp, vertical = 7.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MiniIconButton(Icons.Rounded.SkipPrevious, "Previous", 46, 26) {
                playback.skipPrevious()
            }
            if (state.loading || state.buffering) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.dp,
                        color = Color.White
                    )
                }
            } else {
                MiniIconButton(
                    imageVector = if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    description = if (state.playing) "Pause" else "Play",
                    size = 48,
                    iconSize = 28
                ) { playback.togglePlayPause() }
            }
            MiniIconButton(Icons.Rounded.SkipNext, "Next", 46, 26) {
                playback.skipNext()
            }
            Spacer(Modifier.width(2.dp))
            MiniPlayerChip(
                track = track,
                progress = progress,
                onClick = onExpand,
                menuOpen = menuOpen,
                onMenuOpenChange = { menuOpen = it },
                onLyrics = openLyrics,
                onQueue = openQueue,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(2.dp))
            MiniIconButton(Icons.Rounded.Lyrics, "Lyrics", 42, 24) { openLyrics() }
            MiniIconButton(Icons.Rounded.QueueMusic, "Queue", 42, 24) { openQueue() }
        }
    }

}

/**
 * Queue sheet drawn in the main window above the app. A 50% black scrim dims
 * the screen; the sheet opens from the bottom and covers the mini player and
 * navigation bar.
 */
@Composable
fun MiniSheetHost(playback: PlaybackManager) {
    val sheets = LocalMiniSheets.current ?: return
    val open = sheets.queueOpen
    AnimatedVisibility(
        visible = open,
        enter = fadeIn(tween(200)),
        exit = fadeOut(tween(180))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.50f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { sheets.closeAll() }
        )
    }
    AnimatedVisibility(
        visible = open,
        enter = slideInVertically(tween(340, easing = FastOutSlowInEasing)) { it },
        exit = slideOutVertically(tween(260, easing = FastOutLinearInEasing)) { it }
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            QueueSheet(
                playback = playback,
                onClose = { sheets.closeAll() }
            )
        }
    }
}

/** Small compact icon button for the Glass mini player. */
@Composable
private fun MiniIconButton(
    imageVector: ImageVector,
    description: String,
    size: Int,
    iconSize: Int,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = imageVector,
            contentDescription = description,
            tint = Color.White,
            modifier = Modifier.size(iconSize.dp)
        )
    }
}

/** Inner darker glass chip: art, title, artist, progress line and "..." menu. */
@Composable
private fun MiniPlayerChip(
    track: Track,
    progress: Float,
    onClick: () -> Unit,
    menuOpen: Boolean,
    onMenuOpenChange: (Boolean) -> Unit,
    onLyrics: () -> Unit,
    onQueue: () -> Unit,
    modifier: Modifier = Modifier
) {
    val chipShape = RoundedCornerShape(20.dp)
    val album = LocalAlbumColors.current
    Column(
        modifier = modifier
            .clip(chipShape)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(start = 6.dp, end = 0.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ThumbImage(track.thumbs, Modifier.size(40.dp), minPx = 160)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.55f), Offset(0f, 1f), 4f))
                )
                val artists = trackArtists(track)
                if (artists.isNotBlank()) {
                    Text(
                        text = artists,
                        color = Color.White.copy(alpha = 0.82f),
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.55f), Offset(0f, 1f), 4f))
                    )
                }
            }
            Box {
                IconButton(onClick = { onMenuOpenChange(true) }, modifier = Modifier.size(40.dp)) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "More",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { onMenuOpenChange(false) },
                    containerColor = album.gradientBottom.copy(alpha = 0.96f)
                ) {
                    DropdownMenuItem(
                        text = { Text("Lyrics", color = Color.White) },
                        onClick = { onMenuOpenChange(false); onLyrics() }
                    )
                    DropdownMenuItem(
                        text = { Text("Queue", color = Color.White) },
                        onClick = { onMenuOpenChange(false); onQueue() }
                    )
                }
            }
        }
        // Progress line stays inside the chip and is clipped by its rounded edge.
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp),
            color = MaterialTheme.colorScheme.primary,
            trackColor = Color.Transparent,
            gapSize = 0.dp,
            drawStopIndicator = {}
        )
    }
}

/** Find the activity behind a Compose context. */
internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
