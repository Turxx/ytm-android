package com.ytmrs.android.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.ytmrs.android.CoreClient
import com.ytmrs.android.jam.JamManager
import com.ytmrs.android.lyrics.LockLyricsActivity
import com.ytmrs.android.lyrics.LyricsCoordinator
import com.ytmrs.android.lyrics.LyricsStatus
import com.ytmrs.android.downloads.DownloadManager
import com.ytmrs.android.transfer.ImportedPlaylists
import com.ytmrs.android.downloads.DownloadedTrack
import com.ytmrs.android.local.LocalLibrary
import com.ytmrs.android.lyrics.NowPlayingSmoothLine
import com.ytmrs.android.playback.PlaybackManager
import com.ytmrs.android.playback.RepeatMode
import com.ytmrs.android.playback.VideoPrefs
import com.ytmrs.android.playback.VideoQuality
import com.ytmrs.core.Rating
import com.ytmrs.core.Track
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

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

/** A compact bar above the bottom navigation, shown while a queue exists. */
@Composable
fun MiniPlayer(playback: PlaybackManager, onExpand: () -> Unit) {
    val state = playback.state
    val track = state.current ?: return
    val duration = state.durationMs.coerceAtLeast(1L)
    val progress = (state.positionMs.toFloat() / duration).coerceIn(0f, 1f)
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth()) {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                gapSize = 0.dp,
                drawStopIndicator = {}
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onExpand)
                    .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ThumbImage(track.thumbs, Modifier.size(42.dp), minPx = 120)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val artists = trackArtists(track)
                    if (artists.isNotBlank()) {
                        Text(
                            text = artists,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (state.loading || state.buffering) {
                    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                } else {
                    IconButton(onClick = { playback.togglePlayPause() }) {
                        Icon(
                            imageVector = if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (state.playing) "Pause" else "Play",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                IconButton(onClick = { playback.skipNext() }) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Next",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

/** Full-screen now playing view with seek, shuffle, repeat, rating and the queue. */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun NowPlayingScreen(
    playback: PlaybackManager,
    accountVm: AccountViewModel,
    onCollapse: () -> Unit,
    onOpenArtist: (String) -> Unit = {}
) {
    val state = playback.state
    val track = state.current ?: return
    val context = LocalContext.current
    val companion by com.ytmrs.android.PandaPrefs.companionFlow(context).collectAsState(initial = "panda")
    val jam by JamManager.state.collectAsState()
    val downloads by DownloadManager.items.collectAsState()
    val downloadProgress by DownloadManager.progress.collectAsState()
    var showQueue by remember { mutableStateOf(false) }
    var showJam by remember { mutableStateOf(false) }
    var showRemoveDownload by remember { mutableStateOf(false) }
    var dynamicOn by remember { mutableStateOf(DynamicBackgroundPrefs.enabled(context)) }
    val lyricsStatus by LyricsCoordinator.status.collectAsState()
    val lyricLines by LyricsCoordinator.lines.collectAsState()
    val lyricPlain by LyricsCoordinator.plain.collectAsState()
    val lyricSources by LyricsCoordinator.sources.collectAsState()
    val lyricSourceIdx by LyricsCoordinator.selectedSource.collectAsState()
    val translatingLyrics by LyricsCoordinator.translating.collectAsState()
    var showSources by remember { mutableStateOf(false) }
    var showQuality by remember { mutableStateOf(false) }
    var fullscreen by remember { mutableStateOf(false) }
    val dlId = track.id.removePrefix(DownloadedTrack.PREFIX)
    val downloaded = downloads.any { it.videoId == dlId }
    val dlPercent = downloadProgress[dlId]
    val isRemote = !LocalLibrary.isLocal(track.id) && !downloaded
    var dragging by remember(track.id) { mutableStateOf(false) }
    var dragValue by remember(track.id) { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()

    BackHandler { if (fullscreen) fullscreen = false else onCollapse() }
    LaunchedEffect(state.videoHeight) { if (state.videoHeight == 0) fullscreen = false }
    DisposableEffect(Unit) {
        onDispose { PandaTimelineState.bounds = null }
    }

    Box(Modifier.fillMaxSize()) {
    if (dynamicOn) {
        DynamicBackground(
            thumbs = track.thumbs,
            playing = state.playing,
            modifier = Modifier.fillMaxSize()
        )
    }
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = if (dynamicOn) Color.Transparent else MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onCollapse) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Collapse",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
                Text(
                    text = "NOW PLAYING",
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    letterSpacing = 1.sp
                )
                IconButton(onClick = { playback.toggleAutoplay() }) {
                    Icon(
                        imageVector = Icons.Rounded.AllInclusive,
                        contentDescription = if (state.autoplay) "Autoplay on" else "Autoplay off",
                        tint = if (state.autoplay) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { showJam = true }) {
                    Icon(
                        imageVector = Icons.Rounded.Groups,
                        contentDescription = if (jam.inRoom) "Listen Together room ${jam.code}"
                        else "Listen Together",
                        tint = if (jam.inRoom) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (!LocalLibrary.isLocal(track.id)) {
                    IconButton(onClick = {
                        when {
                            downloaded -> showRemoveDownload = true
                            dlPercent != null -> {}
                            else -> DownloadManager.download(context, track)
                        }
                    }) {
                        Icon(
                            imageVector = if (downloaded) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                            contentDescription = when {
                                downloaded -> "Remove download"
                                dlPercent != null -> "Downloading $dlPercent%"
                                else -> "Download"
                            },
                            tint = if (downloaded || dlPercent != null) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = { showQueue = true }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                        contentDescription = "Queue",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (state.videoHeight > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!fullscreen) {
                            AndroidView(
                                factory = { ctx ->
                                    PlayerView(ctx).apply {
                                        useController = false
                                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                        setShutterBackgroundColor(android.graphics.Color.BLACK)
                                        player = playback.player
                                    }
                                },
                                update = { it.player = playback.player },
                                modifier = Modifier.fillMaxSize()
                            )
                            if (state.loading || (state.buffering && !state.playing)) {
                                CircularProgressIndicator(color = Color.White)
                            }
                            IconButton(
                                onClick = { fullscreen = true },
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(4.dp)
                                    .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(50))
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Fullscreen,
                                    contentDescription = "Full screen",
                                    tint = Color.White
                                )
                            }
                        } else {
                            Box(Modifier.fillMaxSize().background(Color.Black))
                        }
                    }
                } else {
                    ThumbImage(
                        thumbs = track.thumbs,
                        modifier = Modifier
                            .fillMaxWidth(0.72f)
                            .aspectRatio(1f),
                        minPx = 544
                    )
                }
            }
            if (isRemote) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = state.videoHeight == 0,
                        onClick = { if (state.videoHeight > 0) playback.toggleVideo() },
                        label = { Text("Song") }
                    )
                    Spacer(Modifier.width(8.dp))
                    FilterChip(
                        selected = state.videoHeight > 0,
                        onClick = { if (state.videoHeight == 0) playback.toggleVideo() },
                        label = { Text("Video") }
                    )
                    if (state.videoHeight > 0) {
                        Spacer(Modifier.width(8.dp))
                        TextButton(onClick = { showQuality = true }) {
                            Text("${VideoPrefs.get(context).label} · ${state.videoHeight}p")
                        }
                    }
                }
            }
            if (dlPercent != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Downloading $dlPercent%",
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center
                )
            }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = track.title,
                    modifier = Modifier.weight(1f, fill = false),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (track.explicit) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "E",
                        modifier = Modifier
                            .background(
                                MaterialTheme.colorScheme.surfaceVariant,
                                RoundedCornerShape(2.dp)
                            )
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 11.sp
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            ArtistLinks(track, onOpenArtist)
            if (accountVm.state.signedIn) {
                var rating by remember(track.id) { mutableStateOf<Rating?>(null) }
                LaunchedEffect(track.id) {
                    rating = try {
                        CoreClient.io { rating(track.id) }
                    } catch (_: Exception) {
                        null
                    }
                    CoreClient.persistSession()
                }
                val liked = rating == Rating.LIKE
                val disliked = rating == Rating.DISLIKE
                val change: (Rating, suspend () -> Unit) -> Unit = { next, call ->
                    val before = rating
                    rating = next
                    scope.launch {
                        try {
                            call()
                            CoreClient.persistSession()
                        } catch (e: Exception) {
                            rating = before
                            accountVm.notice(e.message ?: "Could not change the rating")
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = {
                        if (liked) {
                            change(Rating.INDIFFERENT) { CoreClient.io { like(track.id, false) } }
                        } else {
                            change(Rating.LIKE) { CoreClient.io { like(track.id, true) } }
                        }
                    }) {
                        Icon(
                            imageVector = Icons.Rounded.ThumbUp,
                            contentDescription = if (liked) "Remove like" else "Like",
                            tint = if (liked) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = {
                        if (disliked) {
                            change(Rating.INDIFFERENT) { CoreClient.io { like(track.id, false) } }
                        } else {
                            change(Rating.DISLIKE) { CoreClient.io { dislike(track.id) } }
                        }
                    }) {
                        Icon(
                            imageVector = Icons.Rounded.ThumbDown,
                            contentDescription = if (disliked) "Remove dislike" else "Dislike",
                            tint = if (disliked) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))

            val durationMs = state.durationMs.coerceAtLeast(1L)
            val sliderValue = (if (dragging) dragValue.toLong() else state.positionMs)
                .coerceIn(0L, durationMs)
                .toFloat()
            Slider(
                value = sliderValue,
                onValueChange = {
                    dragging = true
                    dragValue = it
                },
                onValueChangeFinished = {
                    playback.seekTo(dragValue.toLong())
                    dragging = false
                },
                valueRange = 0f..durationMs.toFloat(),
                enabled = !state.loading && state.durationMs > 0,
                modifier = Modifier.onGloballyPositioned { coords ->
                    PandaTimelineState.bounds = coords.boundsInRoot()
                }
            )
            Row(Modifier.fillMaxWidth()) {
                Text(
                    text = formatMs(sliderValue.toLong()),
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp
                )
                Text(
                    text = formatMs(state.durationMs),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp
                )
            }
            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { playback.toggleShuffle() }) {
                    Icon(
                        imageVector = Icons.Rounded.Shuffle,
                        contentDescription = if (state.shuffle) "Shuffle on" else "Shuffle off",
                        tint = if (state.shuffle) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton(onClick = { playback.skipPrevious() }) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = "Previous",
                        modifier = Modifier.size(34.dp),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
                FilledIconButton(
                    onClick = { playback.togglePlayPause() },
                    modifier = Modifier.size(68.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    if (state.loading || state.buffering) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 3.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(
                            imageVector = if (state.playing) Icons.Rounded.Pause
                            else Icons.Rounded.PlayArrow,
                            contentDescription = if (state.playing) "Pause" else "Play",
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }
                IconButton(onClick = { playback.skipNext() }) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Next",
                        modifier = Modifier.size(34.dp),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton(onClick = { playback.cycleRepeat() }) {
                    Icon(
                        imageVector = if (state.repeat == RepeatMode.ONE) Icons.Rounded.RepeatOne
                        else Icons.Rounded.Repeat,
                        contentDescription = when (state.repeat) {
                            RepeatMode.OFF -> "Repeat off"
                            RepeatMode.ALL -> "Repeat all"
                            RepeatMode.ONE -> "Repeat one"
                        },
                        tint = if (state.repeat == RepeatMode.OFF) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.primary
                    )
                }
            }
            if (companion == "prax") {
                Spacer(Modifier.height(8.dp))
                CompanionBar(playback = playback)
            }
            Spacer(Modifier.height(10.dp))

            // Lyrics card: smooth karaoke line, translation and source picker.
            val selectedSource = lyricSources.getOrNull(lyricSourceIdx)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { LockLyricsActivity.start(context) },
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                tonalElevation = 2.dp
            ) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Lyrics,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "LYRICS",
                            modifier = Modifier.weight(1f),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 11.sp,
                            letterSpacing = 1.sp
                        )
                        if (selectedSource != null) {
                            Text(
                                text = selectedSource.name,
                                color = MaterialTheme.colorScheme.primary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clickable(enabled = lyricSources.size > 1) { showSources = true }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    when {
                        lyricsStatus == LyricsStatus.LOADING -> Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Searching lyrics…",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 14.sp
                            )
                        }
                        lyricLines.isNotEmpty() -> {
                            NowPlayingSmoothLine(
                                playback = playback,
                                lines = lyricLines,
                                litColor = MaterialTheme.colorScheme.onSurface,
                                dimColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.42f)
                            )
                            if (translatingLyrics) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "Translating lyrics…",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 11.sp
                                )
                            }
                        }
                        !lyricPlain.isNullOrBlank() -> Text(
                            text = lyricPlain.orEmpty().trim(),
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 14.sp,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )
                        lyricsStatus == LyricsStatus.NOT_FOUND -> Text(
                            text = "No lyrics found for this song.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 14.sp
                        )
                        else -> Text(
                            text = "Tap to open lyrics",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 14.sp
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }
            Spacer(Modifier.height(10.dp))

            // Volume control under the lyrics.
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = {
                    playback.setVolume(if (state.volume > 0f) 0f else 1f)
                }) {
                    Icon(
                        imageVector = if (state.volume > 0f) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                        contentDescription = if (state.volume > 0f) "Mute" else "Unmute",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
                Slider(
                    value = state.volume,
                    onValueChange = { playback.setVolume(it) },
                    valueRange = 0f..1f,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${(state.volume * 100).roundToInt()}%",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    modifier = Modifier.width(42.dp)
                )
            }

            Spacer(Modifier.height(4.dp))
            val upcoming = state.queue.size - (state.index + 1)
            if (upcoming > 0) {
                Text(
                    text = "$upcoming in queue",
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showQueue = true }
                        .padding(vertical = 10.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
    }

    if (fullscreen && state.videoHeight > 0) {
        FullscreenVideo(playback = playback, track = track, onExit = { fullscreen = false })
    }

    if (showQueue) {
        QueueSheet(playback, onDismiss = { showQueue = false })
    }

    if (showJam) {
        ListenTogetherDialog(onDismiss = { showJam = false })
    }

    if (showRemoveDownload) {
        AlertDialog(
            onDismissRequest = { showRemoveDownload = false },
            title = { Text("Remove download?") },
            text = { Text("This removes the saved audio, cover and lyrics for this song.") },
            confirmButton = {
                TextButton(onClick = {
                    DownloadManager.remove(context, dlId)
                    showRemoveDownload = false
                }) { Text("Remove") }
            },
            dismissButton = {
                TextButton(onClick = { showRemoveDownload = false }) { Text("Cancel") }
            }
        )
    }

    if (showQuality) {
        val pick: (VideoQuality) -> Unit = { quality ->
            VideoPrefs.set(context, quality)
            showQuality = false
            playback.reapplyVideoQuality()
        }
        AlertDialog(
            onDismissRequest = { showQuality = false },
            title = { Text("Video quality") },
            text = {
                Column {
                    VideoQuality.entries.forEach { quality ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { pick(quality) }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = VideoPrefs.get(context) == quality,
                                onClick = { pick(quality) }
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = quality.label,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 14.sp
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showQuality = false }) { Text("Close") }
            }
        )
    }

    if (showSources && lyricSources.size > 1) {
        AlertDialog(
            onDismissRequest = { showSources = false },
            title = { Text("Lyrics source") },
            text = {
                Column {
                    lyricSources.forEachIndexed { i, source ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    LyricsCoordinator.selectSource(i)
                                    showSources = false
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = i == lyricSourceIdx,
                                onClick = {
                                    LyricsCoordinator.selectSource(i)
                                    showSources = false
                                }
                            )
                            Spacer(Modifier.width(6.dp))
                            Column {
                                Text(
                                    text = source.name,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = if (source.hasTranslation) "${source.syncLabel} · with translation" else source.syncLabel,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSources = false }) { Text("Close") }
            }
        )
    }
}

/** Find the activity behind a Compose context. */
private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Full-screen video with play/pause, seek bar and next, like a video player. */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun FullscreenVideo(playback: PlaybackManager, track: Track, onExit: () -> Unit) {
    val state = playback.state
    val context = LocalContext.current
    val view = LocalView.current
    var controls by remember { mutableStateOf(true) }
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(controls, state.playing) {
        if (controls && state.playing) {
            delay(3000)
            controls = false
        }
    }
    DisposableEffect(Unit) {
        val window = view.context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        controller?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { controls = !controls }
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    player = playback.player
                }
            },
            update = { it.player = playback.player },
            modifier = Modifier.fillMaxSize()
        )
        if (state.loading || (state.buffering && !state.playing)) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = Color.White
            )
        }
        if (controls) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(Color.Black.copy(alpha = 0.5f))
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onExit) {
                    Icon(
                        imageVector = Icons.Rounded.FullscreenExit,
                        contentDescription = "Exit full screen",
                        tint = Color.White
                    )
                }
                Text(
                    text = track.title,
                    modifier = Modifier.weight(1f),
                    color = Color.White,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = VideoPrefs.get(context).label,
                    color = Color.White.copy(alpha = 0.75f),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(end = 12.dp)
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(Color.Black.copy(alpha = 0.5f))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                val duration = state.durationMs.coerceAtLeast(0L)
                val shown = if (dragging) dragValue.toLong() else state.positionMs.coerceAtLeast(0L)
                Slider(
                    value = shown.toFloat().coerceIn(0f, duration.coerceAtLeast(1L).toFloat()),
                    onValueChange = {
                        dragging = true
                        dragValue = it
                    },
                    onValueChangeFinished = {
                        playback.seekTo(dragValue.toLong())
                        dragging = false
                    },
                    valueRange = 0f..duration.coerceAtLeast(1L).toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                        inactiveTrackColor = Color.White.copy(alpha = 0.3f)
                    )
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = {
                        playback.togglePlayPause()
                        controls = true
                    }) {
                        Icon(
                            imageVector = if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (state.playing) "Pause" else "Play",
                            tint = Color.White
                        )
                    }
                    Text(
                        text = formatMs(shown),
                        color = Color.White,
                        fontSize = 12.sp
                    )
                    Text(
                        text = " / ${formatMs(duration)}",
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = {
                        playback.skipNext()
                        controls = true
                    }) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = "Next",
                            tint = Color.White
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueSheet(playback: PlaybackManager, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val state = playback.state
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var playlistTrack by remember { mutableStateOf<com.ytmrs.core.Track?>(null) }
    var playlistName by remember { mutableStateOf("") }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Up next",
                modifier = Modifier.weight(1f),
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            if (state.queue.size > 1) {
                TextButton(onClick = {
                    playback.clearQueue()
                    onDismiss()
                }) {
                    Text("Clear queue")
                }
            }
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 460.dp)
                .padding(bottom = 24.dp)
        ) {
            itemsIndexed(state.queue) { i, track ->
                val current = i == state.index
                if (i == state.autoplayIndex && !current) {
                    Text(
                        text = "AUTOPLAY",
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 11.sp,
                        letterSpacing = 1.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            playback.jumpTo(i)
                            onDismiss()
                        }
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ThumbImage(track.thumbs, Modifier.size(44.dp), minPx = 120)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            color = if (current) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val artists = trackArtists(track)
                        if (artists.isNotBlank()) {
                            Text(
                                text = artists,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!LocalLibrary.isLocal(track.id)) {
                            val dlId = track.id.removePrefix(DownloadedTrack.PREFIX)
                            val downloaded = DownloadManager.items.value.any { it.videoId == dlId }
                            IconButton(onClick = {
                                if (!downloaded) DownloadManager.download(context, track)
                            }) {
                                Icon(
                                    imageVector = if (downloaded) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                                    contentDescription = if (downloaded) "Downloaded" else "Download",
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        TextButton(onClick = {
                            playlistTrack = track
                            playlistName = track.title
                        }) {
                            Text("Save", fontSize = 11.sp)
                        }
                        IconButton(onClick = { playback.removeAt(i) }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Remove from queue",
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    if (playlistTrack != null) {
        AlertDialog(
            onDismissRequest = { playlistTrack = null },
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
                    val track = playlistTrack
                    if (track != null) {
                        ImportedPlaylists.add(
                            context,
                            playlistName.trim().ifBlank { track.title },
                            listOf(track)
                        )
                    }
                    playlistTrack = null
                    playlistName = ""
                }) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { playlistTrack = null }) { Text("Cancel") }
            }
        )
    }
    }
}
