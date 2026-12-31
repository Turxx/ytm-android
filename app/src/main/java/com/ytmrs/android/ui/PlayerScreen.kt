package com.ytmrs.android.ui

import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.widget.Toast
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.view.OrientationEventListener
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Headset
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.ThumbUpOffAlt
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.palette.graphics.Palette
import coil.Coil
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.ytmrs.android.CoreClient
import com.ytmrs.android.downloads.DownloadManager
import com.ytmrs.android.downloads.DownloadedTrack
import com.ytmrs.android.jam.JamManager
import com.ytmrs.android.jellyfin.JellyfinStore
import com.ytmrs.android.local.LocalLibrary
import com.ytmrs.android.lyrics.LockLyricsActivity
import com.ytmrs.android.lyrics.LyricLine
import com.ytmrs.android.lyrics.LyricsCoordinator
import com.ytmrs.android.lyrics.LyricsSource
import com.ytmrs.android.lyrics.LyricsStatus
import com.ytmrs.android.lyrics.NowPlayingSmoothLine
import com.ytmrs.android.playback.AudioPrefs
import com.ytmrs.android.playback.AudioQuality
import com.ytmrs.android.playback.PlaybackManager
import com.ytmrs.android.playback.PlaybackState
import com.ytmrs.android.playback.RepeatMode
import com.ytmrs.android.playback.VideoPrefs
import com.ytmrs.android.playback.VideoQuality
import com.ytmrs.core.Rating
import com.ytmrs.core.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Video availability checked this session, by song id. */
private val videoAvailableCache = mutableMapOf<String, Boolean>()

/** True while the movie-style video player covers the screen. */
object VideoFullscreenState {
    var active by mutableStateOf(false)
}

private fun blend(a: Color, b: Color, t: Float): Color {
    val f = t.coerceIn(0f, 1f)
    return Color(
        red = a.red + (b.red - a.red) * f,
        green = a.green + (b.green - a.green) * f,
        blue = a.blue + (b.blue - a.blue) * f,
        alpha = 1f
    )
}

/**
 * Now Playing screen: edge-to-edge artwork fading into an artwork palette
 * gradient, marquee title and artists, one lyric line, thin seek bar, big
 * transport controls, system volume, output sheet and a queue view that
 * animates in place of the artwork.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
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
    val activity = context.findActivity()
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val scope = rememberCoroutineScope()
    val jam by JamManager.state.collectAsState()
    val downloads by DownloadManager.items.collectAsState()
    val downloadProgress by DownloadManager.progress.collectAsState()
    val lyricsStatus by LyricsCoordinator.status.collectAsState()
    val lyricLines by LyricsCoordinator.lines.collectAsState()
    val lyricPlain by LyricsCoordinator.plain.collectAsState()
    val lyricSources by LyricsCoordinator.sources.collectAsState()
    val lyricSourceIdx by LyricsCoordinator.selectedSource.collectAsState()
    val translatingLyrics by LyricsCoordinator.translating.collectAsState()

    var queueOpen by remember(track.id) { mutableStateOf(false) }
    var showOutput by remember { mutableStateOf(false) }
    var showJam by remember { mutableStateOf(false) }
    var showRemoveDownload by remember { mutableStateOf(false) }
    var showSources by remember { mutableStateOf(false) }
    var showVideoQuality by remember { mutableStateOf(false) }
    var showAudioQuality by remember { mutableStateOf(false) }
    var fullscreen by remember { mutableStateOf(false) }
    var originalOrientation by remember { mutableStateOf<Int?>(null) }
    var suppressLandscapeFullscreen by remember { mutableStateOf(false) }
    var portraitHold by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val window = activity?.window
    val originalBrightness = remember {
        window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    }
    DisposableEffect(window) {
        onDispose { restoreScreenBrightness(window, originalBrightness) }
    }
    var gestureIndicator by remember { mutableStateOf<PlayerGestureIndicator?>(null) }
    var gestureIndicatorJob by remember { mutableStateOf<Job?>(null) }
    fun showGestureIndicator(next: PlayerGestureIndicator) {
        gestureIndicator = next
        gestureIndicatorJob?.cancel()
        gestureIndicatorJob = scope.launch {
            delay(900)
            gestureIndicator = null
        }
    }

    val dlId = track.id.removePrefix(DownloadedTrack.PREFIX)
    val downloaded = downloads.any { it.videoId == dlId }
    val dlPercent = downloadProgress[dlId]
    val isJellyfin = JellyfinStore.isJellyfin(track.id)
    val isLocalFile = LocalLibrary.isLocal(track.id)
    val isRemote = !isLocalFile && !isJellyfin && !downloaded
    // YouTube Music does not mark most songs as video in its lists, so ask the
    // video stream once per song and remember the answer.
    var probedVideo by remember(track.id) { mutableStateOf(videoAvailableCache[track.id] == true) }
    LaunchedEffect(track.id, isRemote) {
        if (!isRemote) {
            probedVideo = false
            return@LaunchedEffect
        }
        val cached = videoAvailableCache[track.id]
        if (cached != null) {
            probedVideo = cached
            return@LaunchedEffect
        }
        val ok = runCatching { CoreClient.io { videoHls(track.id) } }.isSuccess
        videoAvailableCache[track.id] = ok
        probedVideo = ok
    }
    val videoAvailable = isRemote && (track.video || track.musicVideo || probedVideo)

    // Like state is only available for remote YouTube tracks.
    var rating by remember(track.id) { mutableStateOf<Rating?>(null) }
    LaunchedEffect(track.id, isRemote, accountVm.state.signedIn) {
        if (isRemote && accountVm.state.signedIn) {
            rating = runCatching {
                val r = CoreClient.io { rating(track.id) }
                CoreClient.persistSession()
                r
            }.getOrNull()
        } else {
            rating = null
        }
    }
    val liked = rating == Rating.LIKE
    val disliked = rating == Rating.DISLIKE
    val changeRating: (Rating, suspend () -> Unit) -> Unit = { next, call ->
        val before = rating
        rating = next
        scope.launch {
            try {
                call()
                CoreClient.persistSession()
            } catch (e: Exception) {
                rating = before
                val msg = e.message ?: "Could not change the rating"
                accountVm.notice(msg)
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    val onToggleLike: () -> Unit = {
        if (!accountVm.state.signedIn) {
            accountVm.notice("Sign in to like songs.")
            Toast.makeText(context, "Sign in to like songs.", Toast.LENGTH_SHORT).show()
        } else if (liked) {
            changeRating(Rating.INDIFFERENT) { CoreClient.io { like(track.id, false) } }
        } else {
            changeRating(Rating.LIKE) { CoreClient.io { like(track.id, true) } }
        }
    }
    val onToggleDislike: () -> Unit = {
        if (!accountVm.state.signedIn) {
            accountVm.notice("Sign in to dislike songs.")
            Toast.makeText(context, "Sign in to dislike songs.", Toast.LENGTH_SHORT).show()
        } else if (disliked) {
            changeRating(Rating.INDIFFERENT) { CoreClient.io { like(track.id, false) } }
        } else {
            changeRating(Rating.DISLIKE) { CoreClient.io { dislike(track.id) } }
        }
    }

    val verticalVideo = state.videoWidth > 0 && state.videoHeight > state.videoWidth
    val exitFullscreen: () -> Unit = {
        fullscreen = false
        suppressLandscapeFullscreen = true
        portraitHold = true
        // Show the unchanged portrait Now Playing screen, even while the phone is sideways.
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }
    BackHandler {
        if (fullscreen) exitFullscreen()
        else if (queueOpen) queueOpen = false
        else onCollapse()
    }
    // After leaving fullscreen, hold portrait only until the phone is upright again.
    // Then the original orientation comes back, so landscape rotation opens fullscreen again.
    DisposableEffect(portraitHold, activity) {
        var listener: OrientationEventListener? = null
        if (portraitHold && activity != null) {
            listener = object : OrientationEventListener(context) {
                override fun onOrientationChanged(orientation: Int) {
                    if (orientation == ORIENTATION_UNKNOWN) return
                    val delta = minOf(
                        orientation,
                        360 - orientation,
                        kotlin.math.abs(orientation - 180)
                    )
                    if (delta <= 45) {
                        val orig = originalOrientation
                        if (orig != null) activity.requestedOrientation = orig
                        portraitHold = false
                    }
                }
            }
            if (listener.canDetectOrientation()) {
                listener.enable()
            } else {
                val orig = originalOrientation
                if (orig != null) activity.requestedOrientation = orig
                portraitHold = false
            }
        }
        onDispose { listener?.disable() }
    }
    // Landscape rotation during video opens the separate fullscreen player.
    LaunchedEffect(isLandscape, state.videoHeight, suppressLandscapeFullscreen) {
        if (!isLandscape) {
            suppressLandscapeFullscreen = false
        } else if (state.videoHeight > 0 && !suppressLandscapeFullscreen && !fullscreen) {
            fullscreen = true
        }
    }
    // Fullscreen button works with auto-rotate off. Vertical videos stay in portrait.
    LaunchedEffect(fullscreen, state.videoHeight, verticalVideo) {
        if (!fullscreen) return@LaunchedEffect
        val act = activity ?: return@LaunchedEffect
        if (originalOrientation == null) originalOrientation = act.requestedOrientation
        if (state.videoHeight <= 0) return@LaunchedEffect
        if (verticalVideo) {
            if (act.requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_PORTRAIT) {
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
        } else if (!isLandscape) {
            act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }
    LaunchedEffect(fullscreen) { VideoFullscreenState.active = fullscreen }
    DisposableEffect(Unit) {
        onDispose {
            PandaTimelineState.bounds = null
            VideoFullscreenState.active = false
            val act = activity
            val orig = originalOrientation
            if (act != null && orig != null) act.requestedOrientation = orig
        }
    }

    val style = LocalThemeStyle.current
    val glassNowPlaying = style == AppThemeStyle.GLASS
    val baseColors = LocalAlbumColors.current
    // Glass Now Playing always follows the current album artwork, even when a
    // fixed theme colour or "Match colors to album art" off is set.
    val artColors = rememberAlbumColors(track, enabled = true, style = style)
    val npTarget = if (glassNowPlaying) {
        artColors ?: defaultAlbumColors(AppThemeStyle.GLASS)
    } else {
        artColors ?: baseColors
    }
    val npColors = animateAlbumColors(npTarget, 600)
    val bgTop = npColors.gradientTop
    val bgBottom = npColors.gradientBottom
    val queueProgress = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(queueOpen) {
        queueProgress.animateTo(if (queueOpen) 1f else 0f, tween(320))
    }
    val queueMorph = queueProgress.value

    val dynamicOn = remember { DynamicBackgroundPrefs.enabled(context) }
    val artUrl = remember(track.thumbs) { thumbUrlHigh(track.thumbs) }
    val routes = rememberOutputRoutes()
    val activeDevice = routes.firstOrNull { it.kind != OutputKind.PHONE } ?: routes.firstOrNull()
    val deviceName = activeDevice?.name ?: "This phone"
    val selectedSource = lyricSources.getOrNull(lyricSourceIdx)
    val density = LocalDensity.current

    val actions: @Composable () -> Unit = {
        TrackActions(
            canRate = isRemote,
            liked = liked,
            disliked = disliked,
            menuOpen = menuOpen,
            onMenuOpenChange = { menuOpen = it },
            onToggleLike = onToggleLike,
            onToggleDislike = onToggleDislike,
            downloaded = downloaded,
            dlPercent = dlPercent,
            onDownload = { DownloadManager.download(context, track) },
            onRemoveDownload = { showRemoveDownload = true },
            isRemote = isRemote,
            videoOn = state.videoHeight > 0,
            onToggleVideo = { playback.toggleVideo() },
            onVideoQuality = { showVideoQuality = true },
            onAudioQuality = { showAudioQuality = true },
            jamInRoom = jam.inRoom,
            onJam = { showJam = true }
        )
    }

    CompositionLocalProvider(
        LocalAlbumColors provides if (glassNowPlaying) npColors else baseColors
    ) {
    Box(
        Modifier
            .fillMaxSize()
            // Keep touches on Now Playing from passing through to the screen
            // underneath (for example a Library song row starting a new song).
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent()
                    }
                }
            }
            .background(Brush.verticalGradient(listOf(bgTop, bgBottom)))
    ) {
        if (dynamicOn) {
            DynamicBackground(
                thumbs = track.thumbs,
                playing = state.playing,
                modifier = Modifier.fillMaxSize()
            )
        }
        // Edge-to-edge artwork on the top ~58%, fading into the background.
        if (artUrl != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.58f)
                    .graphicsLayer {
                        alpha = 1f - queueMorph
                        scaleX = 1f - 0.18f * queueMorph
                        scaleY = 1f - 0.18f * queueMorph
                    }
                    .clipToBounds()
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(artUrl)
                        .size(coil.size.Size.ORIGINAL)
                        .crossfade(200)
                        .build(),
                    contentDescription = "Album art",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        // Scrims keep text readable on light and dark artwork.
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.28f),
                    0.16f to Color.Transparent,
                    0.42f to Color.Transparent,
                    0.54f to bgBottom.copy(alpha = 0.88f),
                    0.62f to bgBottom,
                    1f to bgBottom
                )
            )
        )

        // Swipe up or down: left half changes brightness, right half changes volume.
        // It sits under the controls, so buttons and the seek bar keep working.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(window) {
                    val touchSlop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val start = down.position
                        val heightPx = size.height.toFloat().coerceAtLeast(1f)
                        var mode = 0 // 0 = undecided, 1 = vertical swipe, 2 = ignore
                        var base = 0f
                        var brightnessSide = true
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break
                            if (pressed.size > 1) {
                                if (mode == 0) mode = 2
                                continue
                            }
                            val change = pressed[0]
                            if (mode == 0) {
                                val dx = change.position.x - start.x
                                val dy = change.position.y - start.y
                                if (kotlin.math.abs(dy) > touchSlop &&
                                    kotlin.math.abs(dy) > kotlin.math.abs(dx)
                                ) {
                                    mode = 1
                                    brightnessSide = start.x < size.width * 0.5f
                                    base = if (brightnessSide) {
                                        currentScreenBrightness(context, window)
                                    } else {
                                        currentMediaVolumeFraction(context)
                                    }
                                } else if (kotlin.math.abs(dx) > touchSlop) {
                                    mode = 2
                                }
                            }
                            if (mode == 1) {
                                val totalDy = change.position.y - start.y
                                val fraction = (base - totalDy / (heightPx * 0.65f)).coerceIn(0f, 1f)
                                if (brightnessSide) {
                                    val value = setScreenBrightness(window, fraction)
                                    showGestureIndicator(
                                        PlayerGestureIndicator(
                                            "Brightness ${(value * 100).roundToInt()}%",
                                            value
                                        )
                                    )
                                } else {
                                    val value = setMediaVolumeFraction(context, fraction)
                                    showGestureIndicator(
                                        PlayerGestureIndicator(
                                            "Volume ${(value * 100).roundToInt()}%",
                                            value
                                        )
                                    )
                                }
                            }
                            if (mode == 1) change.consume()
                        }
                    }
                }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .graphicsLayer { translationY = dragOffset }
        ) {
            // Drag handle: swipe down to collapse.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(30.dp)
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragStart = { dragOffset = 0f },
                            onDragCancel = { dragOffset = 0f },
                            onDragEnd = {
                                val threshold = with(density) { 90.dp.toPx() }
                                if (dragOffset > threshold) onCollapse()
                                dragOffset = 0f
                            }
                        ) { change, dragAmount ->
                            change.consume()
                            dragOffset = (dragOffset + dragAmount).coerceAtLeast(0f)
                        }
                    },
                contentAlignment = Alignment.TopCenter
            ) {
                Box(
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .size(width = 38.dp, height = 4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.45f))
                )
            }

            // Top area: either the player info (art fades out) or the queue.
            Box(Modifier.fillMaxWidth().weight(1f)) {
                AnimatedContent(
                    targetState = queueOpen,
                    transitionSpec = { fadeIn(tween(240)) togetherWith fadeOut(tween(140)) },
                    label = "npQueue"
                ) { open ->
                    if (open) {
                        QueueView(
                            playback = playback,
                            onOpenArtist = onOpenArtist,
                            modifier = Modifier.fillMaxSize(),
                            trailing = actions
                        )
                    } else {
                        PlayerTopContent(
                            playback = playback,
                            track = track,
                            state = state,
                            onOpenArtist = onOpenArtist,
                            onBack = onCollapse,
                            fullscreen = fullscreen,
                            onFullscreen = { fullscreen = true },
                            videoAvailable = videoAvailable,
                            onPlayVideo = {
                                playback.toggleVideo()
                                fullscreen = true
                            },
                            audioSelectable = isRemote && state.videoHeight <= 0,
                            onAudioQuality = { showAudioQuality = true },
                            trailing = actions
                        )
                    }
                }
            }

            // Fixed bottom block: lyric line, progress, controls, volume, bottom row.
            PlayerBottomBlock(
                playback = playback,
                lyricsStatus = lyricsStatus,
                lyricLines = lyricLines,
                lyricPlain = lyricPlain,
                translatingLyrics = translatingLyrics,
                hasSourceChoice = lyricSources.size > 1,
                onOpenLyrics = { LockLyricsActivity.start(context) },
                onOpenSources = { showSources = true },
                jamInRoom = jam.inRoom,
                onOpenOutput = { showOutput = true },
                onOpenJam = { showJam = true },
                queueOpen = queueOpen,
                onToggleQueue = { queueOpen = !queueOpen },
                deviceName = deviceName
            )
        }

        PlayerGestureIndicatorBadge(
            indicator = gestureIndicator,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .systemBarsPadding()
                .padding(top = 72.dp)
        )
    }

    if (fullscreen) {
        FullscreenVideo(playback = playback, track = track, onExit = exitFullscreen)
    }
    if (showOutput) {
        OutputSheet(playback = playback, onDismiss = { showOutput = false })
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
    if (showVideoQuality) {
        val pick: (VideoQuality) -> Unit = { quality ->
            VideoPrefs.set(context, quality)
            showVideoQuality = false
            playback.reapplyVideoQuality()
        }
        AlertDialog(
            onDismissRequest = { showVideoQuality = false },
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
                TextButton(onClick = { showVideoQuality = false }) { Text("Close") }
            }
        )
    }
    if (showAudioQuality) {
        val selected = AudioPrefs.get(context)
        val pick: (AudioQuality) -> Unit = { quality ->
            AudioPrefs.set(context, quality)
            showAudioQuality = false
            playback.reapplyAudioQuality()
        }
        AlertDialog(
            onDismissRequest = { showAudioQuality = false },
            title = { Text("Audio quality") },
            text = {
                Column {
                    if (state.audioInfo.isNotBlank()) {
                        Text(
                            text = "Playing: ${state.audioInfo}",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }
                    if (state.headphones.connected) {
                        val bestOn = AudioPrefs.headphoneBoost(context) && selected != AudioQuality.DATA_SAVER
                        Text(
                            text = "Headphones: ${state.headphones.label()}" +
                                if (bestOn) " · best quality on" else "",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }
                    AudioQuality.entries.forEach { quality ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { pick(quality) }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selected == quality,
                                onClick = { pick(quality) }
                            )
                            Spacer(Modifier.width(6.dp))
                            Column {
                                Text(
                                    text = quality.label,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = quality.summary,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAudioQuality = false }) { Text("Close") }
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
                                    text = if (source.hasTranslation) "${source.syncLabel} · with translation"
                                    else source.syncLabel,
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
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlayerTopContent(
    playback: PlaybackManager,
    track: Track,
    state: PlaybackState,
    onOpenArtist: (String) -> Unit,
    onBack: () -> Unit,
    fullscreen: Boolean,
    onFullscreen: () -> Unit,
    videoAvailable: Boolean,
    onPlayVideo: () -> Unit,
    audioSelectable: Boolean,
    onAudioQuality: () -> Unit,
    trailing: @Composable () -> Unit
) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().padding(horizontal = 22.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = Color.White,
                    modifier = Modifier.size(26.dp)
                )
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { shareTrack(context, track) }, modifier = Modifier.size(40.dp)) {
                Icon(
                    imageVector = Icons.Rounded.Share,
                    contentDescription = "Share song",
                    tint = Color.White,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = "Playing from ${state.source}",
            modifier = Modifier.fillMaxWidth(),
            color = Color.White.copy(alpha = 0.85f),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            style = TextStyle(shadow = PlayerTextShadow)
        )
        val showVideoPill = videoAvailable && state.videoHeight <= 0
        val showAudioPill = state.audioBadge.isNotBlank()
        if (showAudioPill || showVideoPill) {
            Spacer(Modifier.height(6.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (showAudioPill) {
                    val audioChipBase = if (LocalThemeStyle.current == AppThemeStyle.GLASS) {
                        Modifier.glassSurface(
                            shape = RoundedCornerShape(50),
                            tint = LocalAlbumColors.current.surfaceTint,
                            radius = 24.dp
                        )
                    } else {
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.40f))
                    }
                    Row(
                        modifier = audioChipBase
                            .then(if (audioSelectable) Modifier.clickable { onAudioQuality() } else Modifier)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = state.audioBadge,
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (showVideoPill) {
                    val chipModifier = if (LocalThemeStyle.current == AppThemeStyle.GLASS) {
                        Modifier
                            .glassSurface(
                                shape = RoundedCornerShape(50),
                                tint = LocalAlbumColors.current.surfaceTint,
                                radius = 24.dp
                            )
                            .clickable { onPlayVideo() }
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    } else {
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.40f))
                            .clickable { onPlayVideo() }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    }
                    Row(
                        modifier = chipModifier,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Movie,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = "Video available",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
        if (state.videoHeight > 0 && !fullscreen) {
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier.fillMaxWidth().weight(1f).padding(vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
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
                    IconButton(
                        onClick = onFullscreen,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(4.dp)
                            .background(Color.Black.copy(alpha = 0.45f), CircleShape)
                    ) {
                        Icon(Icons.Rounded.Fullscreen, contentDescription = "Full screen", tint = Color.White)
                    }
                }
            }
        } else {
            Spacer(Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                MarqueeText(
                    text = track.title,
                    color = Color.White,
                    fontSize = 23.sp,
                    fontWeight = FontWeight.Bold,
                    shadow = PlayerTextShadow,
                    modifier = Modifier.fillMaxWidth()
                )
                MarqueeArtists(
                    artists = track.artists,
                    onOpenArtist = onOpenArtist,
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 15.sp,
                    shadow = PlayerTextShadow,
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp)
                )
            }
            Spacer(Modifier.width(6.dp))
            trailing()
        }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun TrackActions(
    canRate: Boolean,
    liked: Boolean,
    disliked: Boolean,
    menuOpen: Boolean,
    onMenuOpenChange: (Boolean) -> Unit,
    onToggleLike: () -> Unit,
    onToggleDislike: () -> Unit,
    downloaded: Boolean,
    dlPercent: Int?,
    onDownload: () -> Unit,
    onRemoveDownload: () -> Unit,
    isRemote: Boolean,
    videoOn: Boolean,
    onToggleVideo: () -> Unit,
    onVideoQuality: () -> Unit,
    onAudioQuality: () -> Unit,
    jamInRoom: Boolean,
    onJam: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (canRate) {
            IconButton(onClick = onToggleLike) {
                Icon(
                    imageVector = if (liked) Icons.Rounded.ThumbUp else Icons.Rounded.ThumbUpOffAlt,
                    contentDescription = if (liked) "Remove like" else "Like",
                    tint = if (liked) MaterialTheme.colorScheme.primary else Color.White,
                    modifier = Modifier.size(26.dp)
                )
            }
        }
        Box {
            IconButton(onClick = { onMenuOpenChange(true) }) {
                Icon(
                    imageVector = Icons.Rounded.MoreHoriz,
                    contentDescription = "More options",
                    tint = Color.White,
                    modifier = Modifier.size(26.dp)
                )
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { onMenuOpenChange(false) }) {
                if (canRate) {
                    DropdownMenuItem(
                        text = { Text(if (disliked) "Remove dislike" else "Dislike") },
                        leadingIcon = { Icon(Icons.Rounded.ThumbDown, contentDescription = null) },
                        onClick = {
                            onMenuOpenChange(false)
                            onToggleDislike()
                        }
                    )
                }
                if (isRemote) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                when {
                                    dlPercent != null -> "Downloading $dlPercent%"
                                    downloaded -> "Remove download"
                                    else -> "Download"
                                }
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = if (downloaded) Icons.Rounded.DownloadDone
                                else Icons.Rounded.Download,
                                contentDescription = null
                            )
                        },
                        onClick = {
                            onMenuOpenChange(false)
                            when {
                                downloaded -> onRemoveDownload()
                                dlPercent != null -> {}
                                else -> onDownload()
                            }
                        }
                    )
                }
                DropdownMenuItem(
                    text = { Text("Listen Together") },
                    leadingIcon = { Icon(Icons.Rounded.Groups, contentDescription = null) },
                    onClick = {
                        onMenuOpenChange(false)
                        onJam()
                    }
                )
                if (isRemote) {
                    DropdownMenuItem(
                        text = { Text(if (videoOn) "Play song" else "Play video") },
                        leadingIcon = {
                            Icon(
                                imageVector = if (videoOn) Icons.Rounded.MusicNote
                                else Icons.Rounded.Movie,
                                contentDescription = null
                            )
                        },
                        onClick = {
                            onMenuOpenChange(false)
                            onToggleVideo()
                        }
                    )
                    if (videoOn) {
                        DropdownMenuItem(
                            text = { Text("Video quality") },
                            leadingIcon = { Icon(Icons.Rounded.HighQuality, contentDescription = null) },
                            onClick = {
                                onMenuOpenChange(false)
                                onVideoQuality()
                            }
                        )
                    } else {
                        DropdownMenuItem(
                            text = { Text("Audio quality") },
                            leadingIcon = { Icon(Icons.Rounded.GraphicEq, contentDescription = null) },
                            onClick = {
                                onMenuOpenChange(false)
                                onAudioQuality()
                            }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlayerBottomBlock(
    playback: PlaybackManager,
    lyricsStatus: LyricsStatus,
    lyricLines: List<LyricLine>,
    lyricPlain: String?,
    translatingLyrics: Boolean,
    hasSourceChoice: Boolean,
    onOpenLyrics: () -> Unit,
    onOpenSources: () -> Unit,
    jamInRoom: Boolean,
    onOpenOutput: () -> Unit,
    onOpenJam: () -> Unit,
    queueOpen: Boolean,
    onToggleQueue: () -> Unit,
    deviceName: String
) {
    val state = playback.state
    val volume = rememberMediaVolume()

    Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp)) {
        // One lyric line above the seek bar: tap opens full lyrics, long press picks the source.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .combinedClickable(
                    onClick = onOpenLyrics,
                    onLongClick = { if (hasSourceChoice) onOpenSources() }
                )
                .padding(vertical = 6.dp)
        ) {
            when {
                lyricsStatus == LyricsStatus.LOADING -> Text(
                    text = "Finding the words…",
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    style = TextStyle(shadow = PlayerTextShadow)
                )
                lyricLines.isNotEmpty() -> Column {
                    NowPlayingSmoothLine(
                        playback = playback,
                        lines = lyricLines,
                        litColor = Color.White,
                        dimColor = Color.White.copy(alpha = 0.42f),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (translatingLyrics) {
                        Text(
                            text = "Translating lyrics…",
                            color = Color.White.copy(alpha = 0.6f),
                            fontSize = 11.sp
                        )
                    }
                }
                !lyricPlain.isNullOrBlank() -> Text(
                    text = lyricPlain.orEmpty().trim().lineSequence().firstOrNull().orEmpty(),
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(shadow = PlayerTextShadow)
                )
                lyricsStatus == LyricsStatus.NOT_FOUND -> Text(
                    text = "No lyrics found for this song",
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 15.sp,
                    style = TextStyle(shadow = PlayerTextShadow)
                )
                else -> Text(
                    text = "Lyrics",
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 15.sp,
                    style = TextStyle(shadow = PlayerTextShadow)
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        PlayerProgress(playback)
        Spacer(Modifier.height(4.dp))

        // Transport controls: large, no circle behind.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            SkipButton(
                previous = true,
                trigger = state.skipSignal.prev,
                onClick = { playback.skipPrevious() },
                buttonSize = 52.dp,
                iconWidth = 30.dp,
                iconHeight = 22.dp
            )
            Spacer(Modifier.width(22.dp))
            if (LocalThemeStyle.current == AppThemeStyle.GLASS) {
                Box(
                    modifier = Modifier
                        .glassCircle(tint = LocalAlbumColors.current.surfaceTint, strong = true)
                        .padding(7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    PlayPauseButton(
                        playing = state.playing,
                        loading = state.loading || state.buffering,
                        onClick = { playback.togglePlayPause() },
                        buttonSize = 64.dp
                    )
                }
            } else {
                PlayPauseButton(
                    playing = state.playing,
                    loading = state.loading || state.buffering,
                    onClick = { playback.togglePlayPause() },
                    buttonSize = 64.dp
                )
            }
            Spacer(Modifier.width(22.dp))
            SkipButton(
                previous = false,
                trigger = state.skipSignal.next,
                onClick = { playback.skipNext() },
                buttonSize = 52.dp,
                iconWidth = 30.dp,
                iconHeight = 22.dp
            )
        }
        Spacer(Modifier.height(4.dp))
        VolumeBar(volume = volume, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(10.dp))

        // Bottom row: lyrics, pill (audio output + Listen Together), queue with badges.
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onOpenLyrics) {
                Icon(Icons.Rounded.Lyrics, contentDescription = "Lyrics", tint = Color.White)
            }
            Spacer(Modifier.weight(1f))
            Row(
                modifier = if (LocalThemeStyle.current == AppThemeStyle.GLASS) {
                    Modifier
                        .height(46.dp)
                        .glassSurface(
                            shape = RoundedCornerShape(50),
                            tint = LocalAlbumColors.current.surfaceTint,
                            strong = true,
                            radius = 26.dp
                        )
                } else {
                    Modifier
                        .height(46.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.14f))
                },
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onOpenOutput, modifier = Modifier.size(50.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Headset,
                        contentDescription = "Audio output",
                        tint = Color.White,
                        modifier = Modifier.size(23.dp)
                    )
                }
                Box(Modifier.width(1.dp).height(22.dp).background(Color.White.copy(alpha = 0.22f)))
                IconButton(onClick = onOpenJam, modifier = Modifier.size(50.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Person,
                        contentDescription = if (jamInRoom) "Listen Together, in a room" else "Listen Together",
                        tint = if (jamInRoom) Color(0xFFFFE9A0) else Color.White,
                        modifier = Modifier.size(23.dp)
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Box(contentAlignment = Alignment.Center) {
                IconButton(onClick = onToggleQueue) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                        contentDescription = if (queueOpen) "Close queue" else "Open queue",
                        tint = Color.White,
                        modifier = Modifier
                            .size(32.dp)
                            .background(
                                if (queueOpen) Color.White.copy(alpha = 0.20f) else Color.Transparent,
                                CircleShape
                            )
                            .padding(3.dp)
                    )
                }
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 2.dp, y = (-2).dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (state.repeat != RepeatMode.OFF) {
                        Icon(
                            imageVector = if (state.repeat == RepeatMode.ONE) Icons.Rounded.RepeatOne
                            else Icons.Rounded.Repeat,
                            contentDescription = "Repeat on",
                            tint = Color(0xFFFFE9A0),
                            modifier = Modifier.size(11.dp)
                        )
                    }
                    if (state.autoplay) {
                        Icon(
                            imageVector = Icons.Rounded.AllInclusive,
                            contentDescription = "Autoplay on",
                            tint = Color(0xFFFFE9A0),
                            modifier = Modifier.size(11.dp)
                        )
                    }
                }
            }
        }
        Text(
            text = deviceName,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp),
            color = Color.White.copy(alpha = 0.72f),
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            style = TextStyle(shadow = PlayerTextShadow)
        )
        Spacer(Modifier.height(2.dp))
    }
}

/** Thin rounded seek bar with elapsed and -remaining labels. Thickens while dragging. */
@Composable
private fun PlayerProgress(playback: PlaybackManager) {
    val state = playback.state
    val duration = state.durationMs.coerceAtLeast(0L)
    val durationNow by rememberUpdatedState(duration)
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    val fraction = if (dragging) dragFraction
    else if (duration > 0) (state.positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val elapsed = if (dragging) (dragFraction * duration).toLong() else state.positionMs.coerceAtLeast(0L)
    val remaining = if (duration > 0) (duration - elapsed).coerceAtLeast(0L) else 0L
    val glass = LocalThemeStyle.current == AppThemeStyle.GLASS
    val accent = LocalAlbumColors.current.accent
    val barHeight by animateDpAsState(
        if (glass) (if (dragging) 34.dp else 30.dp) else if (dragging) 9.dp else 5.dp,
        tween(140),
        label = "seekThick"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            // The whole progress block takes the touch, so it is easy to grab.
            .pointerInput(playback) {
                val width = size.width.coerceAtLeast(1)
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    dragging = true
                    dragFraction = (down.position.x / width).coerceIn(0f, 1f)
                    down.consume()
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            dragFraction = (change.position.x / width).coerceIn(0f, 1f)
                            change.consume()
                            if (!change.pressed) break
                        }
                    } finally {
                        val total = durationNow
                        if (total > 0L) playback.seekTo((dragFraction * total).toLong())
                        dragging = false
                    }
                }
            }
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .onGloballyPositioned { coords -> PandaTimelineState.bounds = coords.boundsInRoot() },
            contentAlignment = Alignment.CenterStart
        ) {
            Canvas(Modifier.fillMaxWidth().height(barHeight)) {
                if (glass) {
                    // Waveform seek bar: soft rounded bars, filled in the album accent.
                    val w = size.width * fraction
                    val bars = 46
                    val gap = size.width / (bars * 2.1f)
                    val barW = ((size.width - gap * (bars - 1)) / bars).coerceAtLeast(1.5f)
                    val cy = size.height / 2f
                    for (i in 0 until bars) {
                        val t = i / (bars - 1f)
                        val wave = kotlin.math.abs(kotlin.math.sin(i * 0.63f) + 0.55f * kotlin.math.sin(i * 1.37f + 1f))
                        val h = size.height * (0.22f + 0.78f * (wave / 1.55f).coerceIn(0f, 1f))
                        val x = i * (barW + gap) + barW / 2f
                        val played = x <= w
                        drawLine(
                            color = if (played) accent else Color.White.copy(alpha = 0.28f),
                            start = Offset(x, cy - h / 2f),
                            end = Offset(x, cy + h / 2f),
                            strokeWidth = barW,
                            cap = StrokeCap.Round
                        )
                    }
                    if (dragging) {
                        val cx = w.coerceIn(0f, size.width)
                        drawCircle(color = Color.White, radius = 7.dp.toPx(), center = Offset(cx, cy))
                        drawCircle(color = accent, radius = 5.dp.toPx(), center = Offset(cx, cy))
                    }
                    return@Canvas
                }
                val r = size.height / 2f
                val cy = size.height / 2f
                // Track.
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.24f),
                    cornerRadius = CornerRadius(r, r)
                )
                val w = size.width * fraction
                if (w > 0f) {
                    // Soft glow around the filled part of the bar.
                    val glowY = cy - r
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            0f to Color.White.copy(alpha = 0.20f),
                            1f to Color.White.copy(alpha = 0.32f)
                        ),
                        topLeft = Offset(-r, glowY - r * 0.9f),
                        size = Size(w + r * 2f, size.height + r * 1.8f),
                        cornerRadius = CornerRadius(r * 2.2f, r * 2.2f)
                    )
                    // Bright core of the filled bar.
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.96f),
                        size = Size(w, size.height),
                        cornerRadius = CornerRadius(r, r)
                    )
                    // Glowing tip at the end of the progress.
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to Color.White.copy(alpha = 0.55f),
                            0.5f to Color.White.copy(alpha = 0.18f),
                            1f to Color.Transparent,
                            center = Offset(w.coerceIn(0f, size.width), cy),
                            radius = r * 5.5f
                        ),
                        radius = r * 5.5f,
                        center = Offset(w.coerceIn(0f, size.width), cy)
                    )
                }
                if (dragging) {
                    val cx = w.coerceIn(0f, size.width)
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to Color.White.copy(alpha = 0.65f),
                            1f to Color.Transparent,
                            center = Offset(cx, cy),
                            radius = r * 5f
                        ),
                        radius = r * 5f,
                        center = Offset(cx, cy)
                    )
                    drawCircle(
                        color = Color.White,
                        radius = r * 1.5f,
                        center = Offset(cx, cy)
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Text(
                text = formatMs(elapsed),
                color = Color.White.copy(alpha = 0.85f),
                fontSize = 12.sp,
                style = TextStyle(shadow = PlayerTextShadow)
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "-" + formatMs(remaining),
                color = Color.White.copy(alpha = 0.85f),
                fontSize = 12.sp,
                style = TextStyle(shadow = PlayerTextShadow)
            )
        }
    }
}
