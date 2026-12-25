package com.ytmrs.android.ui

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.ytmrs.android.playback.PlaybackManager
import com.ytmrs.android.playback.RepeatMode
import com.ytmrs.android.transfer.ImportedPlaylists
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sin

/**
 * Frosted-glass "Continue Playing" queue sheet.
 *
 * It is drawn in the main window above the app. A dark album-art tint at 95%,
 * a 1dp top highlight and 28dp top corners.
 */
@Composable
fun QueueSheet(
    playback: PlaybackManager,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val state = playback.state
    val track = state.current ?: return
    val album = LocalAlbumColors.current
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var selecting by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var showPlaylistDialog by remember { mutableStateOf(false) }
    var playlistName by remember { mutableStateOf("") }
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragAccum by remember { mutableFloatStateOf(0f) }
    val rowStepPx = with(density) { 72.dp.toPx() } // 68dp row + 4dp gap

    // Dark album tint: keeps white text readable on bright and dark art.
    val darkTint = lerp(album.gradientBottom, Color(0xFF07050C), 0.55f)
    val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val topHighlight = Brush.verticalGradient(
        listOf(
            Color.White.copy(alpha = 0.42f),
            Color.White.copy(alpha = 0.10f),
            Color.White.copy(alpha = 0.04f)
        )
    )

    // Swipe down on the handle / now-playing block to close.
    val dragOffset = remember { Animatable(0f) }
    val sheetDrag = rememberDraggableState { delta ->
        scope.launch { dragOffset.snapTo((dragOffset.value + delta).coerceAtLeast(0f)) }
    }

    val surface: Modifier = Modifier
        .clip(shape)
        .background(
            Brush.verticalGradient(
                listOf(
                    lerp(darkTint, Color.White, 0.07f).copy(alpha = 0.95f),
                    darkTint.copy(alpha = 0.95f)
                )
            )
        )
        .border(1.dp, topHighlight, shape)

    val listState = rememberLazyListState()
    val fadeTop by remember { derivedStateOf { listState.canScrollBackward } }
    val fadeBottom by remember { derivedStateOf { listState.canScrollForward } }
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .fillMaxHeight(0.92f)
            .graphicsLayer { translationY = dragOffset.value }
            .then(surface)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { }
    ) {
        // Drag handle + now-playing row. Drag here to close the sheet.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .draggable(
                    state = sheetDrag,
                    orientation = Orientation.Vertical,
                    onDragStopped = { velocity ->
                        val threshold = with(density) { 110.dp.toPx() }
                        if (dragOffset.value > threshold || velocity > 900f) {
                            onClose()
                        } else {
                            dragOffset.animateTo(0f, spring())
                        }
                    }
                )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier
                        .size(width = 36.dp, height = 4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.50f))
                )
            }

            // Now-playing row: 64dp art, title, artist and equalizer bars.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(12.dp))
                ) {
                    ThumbImage(track.thumbs, Modifier.fillMaxSize(), minPx = 240)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    MarqueeText(
                        text = track.title,
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        shadow = PlayerTextShadow,
                        modifier = Modifier.fillMaxWidth()
                    )
                    val artistNames = track.artists.joinToString(", ") { it.name }
                    if (artistNames.isNotBlank()) {
                        Text(
                            text = artistNames,
                            color = Color.White.copy(alpha = 0.70f),
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                EqualizerBars(playing = state.playing && !state.buffering)
            }
        }

        // Three equal toggle buttons: shuffle, repeat, autoplay.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            QueueToggleButton(
                active = state.shuffle,
                onClick = { playback.toggleShuffle() },
                description = if (state.shuffle) "Shuffle on" else "Shuffle off",
                accent = album.accent,
                onAccent = album.onAccent,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(22.dp))
            }
            QueueToggleButton(
                active = state.repeat != RepeatMode.OFF,
                onClick = { playback.cycleRepeat() },
                description = when (state.repeat) {
                    RepeatMode.OFF -> "Repeat off"
                    RepeatMode.ALL -> "Repeat all"
                    RepeatMode.ONE -> "Repeat one"
                },
                accent = album.accent,
                onAccent = album.onAccent,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = if (state.repeat == RepeatMode.ONE) Icons.Rounded.RepeatOne
                    else Icons.Rounded.Repeat,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp)
                )
            }
            QueueToggleButton(
                active = state.autoplay,
                onClick = { playback.toggleAutoplay() },
                description = if (state.autoplay) "Autoplay on" else "Autoplay off",
                accent = album.accent,
                onAccent = album.onAccent,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.AllInclusive, contentDescription = null, modifier = Modifier.size(22.dp))
            }
        }

        // Pinned section header: title + dynamic source, Select and add.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 8.dp, top = 14.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "Continue Playing",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "From ${state.source}",
                    color = Color.White.copy(alpha = 0.70f),
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TextButton(
                onClick = {
                    selecting = !selecting
                    if (!selecting) selected = emptySet()
                },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                modifier = Modifier.height(40.dp)
            ) {
                Text(
                    text = if (selecting) "Done" else "Select",
                    color = Color.White,
                    fontSize = 14.sp,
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
                enabled = state.queue.isNotEmpty(),
                modifier = Modifier.size(44.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlaylistAdd,
                    contentDescription = "Add selected to playlist",
                    tint = if (selected.isNotEmpty()) album.accent
                    else Color.White.copy(alpha = 0.70f),
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        // Queue list: plain rows, soft top and bottom fade.
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .softVerticalFade(fadeTop = fadeTop, fadeBottom = fadeBottom),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = 2.dp,
                bottom = 24.dp + navBottom
            ),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            itemsIndexed(state.queue, key = { i, t -> "${t.id}#$i" }) { i, item ->
                val isCurrent = i == state.index
                val isSelected = item.id in selected
                val isDragging = draggingId == item.id
                val artists = item.artists.joinToString(", ") { it.name }
                val rowSource = if (state.autoplayIndex >= 0 && i >= state.autoplayIndex) "Autoplay"
                else state.source
                val secondLine = buildString {
                    if (artists.isNotBlank()) append(artists)
                    if (rowSource.isNotBlank()) {
                        if (isNotEmpty()) append(" · ")
                        append("From $rowSource")
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(68.dp)
                        .zIndex(if (isDragging) 1f else 0f)
                        .graphicsLayer {
                            if (isDragging) {
                                scaleX = 1.015f
                                scaleY = 1.015f
                            }
                        }
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (isDragging) Color.White.copy(alpha = 0.14f) else Color.Transparent
                        )
                        .clickable {
                            if (selecting) {
                                selected = if (isSelected) selected - item.id else selected + item.id
                            } else {
                                playback.jumpTo(i)
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (selecting) {
                        Icon(
                            imageVector = if (isSelected) Icons.Rounded.CheckCircle
                            else Icons.Rounded.RadioButtonUnchecked,
                            contentDescription = if (isSelected) "Selected" else "Not selected",
                            tint = if (isSelected) album.accent else Color.White.copy(alpha = 0.80f),
                            modifier = Modifier
                                .padding(start = 10.dp)
                                .size(22.dp)
                        )
                    }
                    Box(
                        Modifier
                            .padding(start = if (selecting) 6.dp else 0.dp)
                            .size(52.dp)
                            .clip(RoundedCornerShape(10.dp))
                    ) {
                        ThumbImage(item.thumbs, Modifier.fillMaxSize(), minPx = 120)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = item.title,
                            color = if (isCurrent) album.accent else Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (secondLine.isNotBlank()) {
                            Text(
                                text = secondLine,
                                color = Color.White.copy(alpha = 0.65f),
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 2.dp)
                            )
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    // Drag handle on the right: hold and drag to reorder.
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .semantics { contentDescription = "Drag to reorder" }
                            .pointerInput(item.id) {
                                detectDragGestures(
                                    onDragStart = {
                                        draggingId = item.id
                                        dragAccum = 0f
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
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
                                        while (dragAccum > rowStepPx * 0.6f && to < queue.lastIndex) {
                                            to++
                                            dragAccum -= rowStepPx
                                        }
                                        while (dragAccum < -rowStepPx * 0.6f && to > 0) {
                                            to--
                                            dragAccum += rowStepPx
                                        }
                                        if (to != from) {
                                            playback.moveQueueItem(from, to)
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DragHandle,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.50f),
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

/** Equal-width toggle button, 44dp high with a 48dp touch target. No outline. */
@Composable
private fun QueueToggleButton(
    active: Boolean,
    onClick: () -> Unit,
    description: String,
    accent: Color,
    onAccent: Color,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(
                    if (active) accent else Color.White.copy(alpha = 0.10f)
                ),
            contentAlignment = Alignment.Center
        ) {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalContentColor provides
                    if (active) onAccent else Color.White
            ) { content() }
        }
    }
}

/** Small animated equalizer bars. They stop when the song is paused. */
@Composable
private fun EqualizerBars(
    playing: Boolean,
    modifier: Modifier = Modifier
) {
    var time by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                time = (time + (now - last) / 1_000_000_000f) % 60f
                last = now
            }
        }
    }
    Canvas(modifier.size(width = 18.dp, height = 16.dp)) {
        val barW = 3.dp.toPx()
        val gap = (size.width - barW * 3f) / 2f
        val speeds = floatArrayOf(4.2f, 5.8f, 3.4f)
        val phases = floatArrayOf(0f, 1.3f, 2.4f)
        for (i in 0 until 3) {
            val frac = if (playing) {
                0.35f + 0.65f * abs(sin(time * speeds[i] + phases[i]))
            } else {
                0.32f
            }
            val h = size.height * frac
            drawRoundRect(
                color = Color.White.copy(alpha = 0.92f),
                topLeft = Offset(i * (barW + gap), size.height - h),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f)
            )
        }
    }
}

/** Softly fades the list content at the top and bottom edges. */
private fun Modifier.softVerticalFade(fadeTop: Boolean, fadeBottom: Boolean): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        if (!fadeTop && !fadeBottom) return@drawWithContent
        if (size.height <= 0f) return@drawWithContent
        val f = 28.dp.toPx().coerceAtMost(size.height / 3f)
        val frac = (f / size.height).coerceIn(0f, 0.4f)
        val stops = buildList {
            if (fadeTop) {
                add(0f to Color.Transparent)
                add(frac to Color.Black)
            } else {
                add(0f to Color.Black)
            }
            if (fadeBottom) {
                add((1f - frac) to Color.Black)
                add(1f to Color.Transparent)
            } else {
                add(1f to Color.Black)
            }
        }
        drawRect(
            brush = Brush.verticalGradient(*stops.toTypedArray()),
            blendMode = BlendMode.DstIn
        )
    }
