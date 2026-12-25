package com.ytmrs.android.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ytmrs.android.playback.PlaybackManager
import com.ytmrs.android.playback.RepeatMode
import com.ytmrs.android.transfer.ImportedPlaylists

internal val PlayerTextShadow = Shadow(
    color = Color.Black.copy(alpha = 0.35f),
    offset = Offset(0f, 2f),
    blurRadius = 8f
)

/**
 * Queue view shown in place of the big artwork. The artwork shrinks into the
 * small header thumbnail while the progress bar, controls and volume stay put.
 * Rows can be dragged to reorder, selected and added to a playlist.
 */
@Composable
fun QueueView(
    playback: PlaybackManager,
    onOpenArtist: (String) -> Unit,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit = {},
    glass: Boolean = false
) {
    val context = LocalContext.current
    val state = playback.state
    val track = state.current ?: return
    val album = LocalAlbumColors.current
    val density = LocalDensity.current
    val rowHeightPx = with(density) { 66.dp.toPx() }
    var selecting by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var showPlaylistDialog by remember { mutableStateOf(false) }
    var playlistName by remember { mutableStateOf("") }
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragAccum by remember { mutableFloatStateOf(0f) }

    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(320)) }
    val thumbScale = 0.55f + 0.45f * appear.value

    Column(modifier.fillMaxWidth()) {
        // Header: the big artwork shrinks into this thumbnail.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 8.dp, top = 2.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .graphicsLayer {
                        scaleX = thumbScale
                        scaleY = thumbScale
                        alpha = appear.value
                    }
            ) {
                ThumbImage(track.thumbs, Modifier.fillMaxSize(), minPx = 120)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                MarqueeText(
                    text = track.title,
                    color = Color.White,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    shadow = PlayerTextShadow,
                    modifier = Modifier.fillMaxWidth()
                )
                MarqueeArtists(
                    artists = track.artists,
                    onOpenArtist = onOpenArtist,
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 13.sp,
                    shadow = PlayerTextShadow,
                    modifier = Modifier.fillMaxWidth().padding(top = 1.dp)
                )
            }
            Spacer(Modifier.width(6.dp))
            trailing()
        }

        // Toggle pills: shuffle, repeat, autoplay.
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            QueueTogglePill(
                active = state.shuffle,
                onClick = { playback.toggleShuffle() },
                description = if (state.shuffle) "Shuffle on" else "Shuffle off",
                modifier = Modifier.weight(1f),
                glassAccent = if (glass) album.accent else null,
                glassOnAccent = album.onAccent,
                glassTint = album.surfaceTint
            ) { Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(20.dp)) }
            QueueTogglePill(
                active = state.repeat != RepeatMode.OFF,
                onClick = { playback.cycleRepeat() },
                description = when (state.repeat) {
                    RepeatMode.OFF -> "Repeat off"
                    RepeatMode.ALL -> "Repeat all"
                    RepeatMode.ONE -> "Repeat one"
                },
                modifier = Modifier.weight(1f),
                glassAccent = if (glass) album.accent else null,
                glassOnAccent = album.onAccent,
                glassTint = album.surfaceTint
            ) {
                Icon(
                    imageVector = if (state.repeat == RepeatMode.ONE) Icons.Rounded.RepeatOne
                    else Icons.Rounded.Repeat,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
            }
            QueueTogglePill(
                active = state.autoplay,
                onClick = { playback.toggleAutoplay() },
                description = if (state.autoplay) "Autoplay on" else "Autoplay off",
                modifier = Modifier.weight(1f),
                glassAccent = if (glass) album.accent else null,
                glassOnAccent = album.onAccent,
                glassTint = album.surfaceTint
            ) { Icon(Icons.Rounded.AllInclusive, contentDescription = null, modifier = Modifier.size(20.dp)) }
        }
        Spacer(Modifier.height(12.dp))

        // Continue Playing header.
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "Continue Playing",
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "From ${state.source}",
                    color = Color.White.copy(alpha = 0.68f),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TextButton(onClick = {
                selecting = !selecting
                if (!selecting) selected = emptySet()
            }) {
                Text(
                    text = if (selecting) "Done" else "Select",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            IconButton(
                onClick = {
                    if (selected.isNotEmpty()) {
                        playlistName = ""
                        showPlaylistDialog = true
                    } else {
                        selecting = true
                    }
                },
                enabled = state.queue.isNotEmpty()
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlaylistAdd,
                    contentDescription = "Add selected to playlist",
                    tint = if (selected.isNotEmpty()) {
                        if (glass) album.accent else Color.White
                    } else Color.White.copy(alpha = 0.45f)
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 14.dp)
        ) {
            itemsIndexed(state.queue, key = { i, t -> "${t.id}#$i" }) { i, item ->
                val isCurrent = i == state.index
                val isSelected = item.id in selected
                val isDragging = draggingId == item.id
                val rowShape = RoundedCornerShape(if (glass) 16.dp else 12.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(66.dp)
                        .clip(rowShape)
                        .then(
                            if (glass) Modifier
                                .background(
                                    when {
                                        isDragging -> album.accent.copy(alpha = 0.30f)
                                        isCurrent -> album.accent.copy(alpha = 0.20f)
                                        else -> Color.White.copy(alpha = 0.05f)
                                    }
                                )
                                .border(
                                    1.dp,
                                    if (isCurrent) album.accent.copy(alpha = 0.55f)
                                    else Color.White.copy(alpha = 0.10f),
                                    rowShape
                                )
                            else Modifier.background(
                                if (isDragging) Color.White.copy(alpha = 0.10f) else Color.Transparent
                            )
                        )
                        .clickable {
                            if (selecting) {
                                selected = if (isSelected) selected - item.id else selected + item.id
                            } else {
                                playback.jumpTo(i)
                            }
                        }
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (selecting) {
                        Icon(
                            imageVector = if (isSelected) Icons.Rounded.CheckCircle
                            else Icons.Rounded.RadioButtonUnchecked,
                            contentDescription = if (isSelected) "Selected" else "Not selected",
                            tint = if (glass && isSelected) album.accent else Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    ThumbImage(item.thumbs, Modifier.size(48.dp), minPx = 120)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        MarqueeText(
                            text = item.title,
                            color = if (isCurrent) {
                                if (glass) album.accent else Color(0xFFFFF2BF)
                            } else Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            shadow = PlayerTextShadow,
                            modifier = Modifier.fillMaxWidth()
                        )
                        MarqueeArtists(
                            artists = item.artists,
                            onOpenArtist = onOpenArtist,
                            color = Color.White.copy(alpha = 0.66f),
                            fontSize = 12.sp,
                            shadow = PlayerTextShadow,
                            modifier = Modifier.fillMaxWidth().padding(top = 1.dp)
                        )
                    }
                    // Drag handle: hold and drag to reorder.
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .pointerInput(item.id) {
                                detectDragGestures(
                                    onDragStart = {
                                        draggingId = item.id
                                        dragAccum = 0f
                                    },
                                    onDragEnd = {
                                        draggingId = null
                                        dragAccum = 0f
                                    },
                                    onDragCancel = {
                                        draggingId = null
                                        dragAccum = 0f
                                    }
                                ) { change, dragAmount ->
                                    change.consume()
                                    dragAccum += dragAmount.y
                                    val queue = playback.state.queue
                                    val from = queue.indexOfFirst { it.id == draggingId }
                                    if (from >= 0) {
                                        var to = from
                                        while (dragAccum > rowHeightPx * 0.6f && to < queue.lastIndex) {
                                            to++
                                            dragAccum -= rowHeightPx
                                        }
                                        while (dragAccum < -rowHeightPx * 0.6f && to > 0) {
                                            to--
                                            dragAccum += rowHeightPx
                                        }
                                        if (to != from) playback.moveQueueItem(from, to)
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DragHandle,
                            contentDescription = "Drag to reorder",
                            tint = Color.White.copy(alpha = 0.55f),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }

    if (showPlaylistDialog) {
        AlbumAlertDialog(
            onDismissRequest = { showPlaylistDialog = false },
            title = { Text("New playlist") },
            text = {
                OutlinedTextField(
                    value = playlistName,
                    onValueChange = { playlistName = it },
                    label = { Text("Playlist name") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val tracks = playback.state.queue.filter { it.id in selected }.distinctBy { it.id }
                    if (tracks.isNotEmpty()) {
                        ImportedPlaylists.add(
                            context,
                            playlistName.trim().ifBlank { "New playlist" },
                            tracks
                        )
                    }
                    showPlaylistDialog = false
                    selecting = false
                    selected = emptySet()
                }) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showPlaylistDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun QueueTogglePill(
    active: Boolean,
    onClick: () -> Unit,
    description: String,
    modifier: Modifier = Modifier,
    glassAccent: Color? = null,
    glassOnAccent: Color = Color.White,
    glassTint: Color = Color.White,
    content: @Composable () -> Unit
) {
    val shape = RoundedCornerShape(50)
    val glass = glassAccent != null
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(shape)
            .background(
                when {
                    glass && active -> glassAccent!!
                    glass -> glassTint.copy(alpha = 0.28f)
                    active -> Color.White.copy(alpha = 0.88f)
                    else -> Color.White.copy(alpha = 0.14f)
                }
            )
            .then(
                if (glass) Modifier.border(1.dp, Color.White.copy(alpha = if (active) 0.45f else 0.22f), shape)
                else Modifier
            )
            .clickable(onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        CompositionLocalProvider(
            LocalContentColor provides when {
                glass && active -> glassOnAccent
                glass -> Color.White
                active -> Color(0xFF2A2A22)
                else -> Color.White
            }
        ) { content() }
    }
}
