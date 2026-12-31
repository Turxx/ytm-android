package com.ytmrs.android.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ytmrs.android.jam.JamManager
import com.ytmrs.android.playback.PlaybackManager
import com.ytmrs.core.Card
import com.ytmrs.core.Target
import com.ytmrs.core.Thumb
import com.ytmrs.core.Track
import kotlin.math.abs
import kotlin.math.sin

/** Full-width artist-style hero image with a title over a dark bottom scrim. */
@Composable
fun DetailHero(
    title: String,
    thumbs: List<Thumb>,
    height: Dp,
    modifier: Modifier = Modifier
) {
    val colors = LocalAlbumColors.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
    ) {
        if (thumbs.isNotEmpty()) {
            ThumbImage(
                thumbs = thumbs,
                modifier = Modifier.fillMaxSize(),
                minPx = 720,
                cornerRadius = 0.dp
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            listOf(colors.gradientTop, colors.gradientMid, colors.gradientBottom)
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                InitialAvatar(
                    name = title,
                    modifier = Modifier.size(120.dp),
                    textSize = 48.sp
                )
            }
        }
        // Lower gradient into the page color plus a dark scrim under the name.
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(0.55f)
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.40f to Color.Black.copy(alpha = 0.35f),
                        0.75f to Color.Black.copy(alpha = 0.60f),
                        1f to MaterialTheme.colorScheme.background
                    )
                )
        )
        Text(
            text = title,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            color = Color.White,
            fontSize = 34.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 38.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Tracks whether the hero is still at the top of an open detail page. */
object DetailHeroVisibility {
    var visible by mutableStateOf(true)
}

/** Bottom space for detail pages: mini player + nav inset + 16dp. */
@Composable
fun detailBottomInset(): Dp = LocalNowPlayingBottomReserved.current + 16.dp

/** Circular back button: 48dp touch target, 44dp visible circle. */
@Composable
fun DetailBackButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClickLabel = "Back", onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (isGlassTheme()) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .glassCircle(strong = true),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = Color.White.copy(alpha = 0.95f),
                    modifier = Modifier.size(24.dp)
                )
            }
        } else {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Back",
                tint = Color.White,
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

/**
 * Transparent collapsing top bar for detail pages. At rest only the back
 * button is visible. Once the hero has scrolled away, a bar background and
 * the small title fade in.
 */
@Composable
fun CollapsingDetailTopBar(
    state: LazyListState,
    title: String,
    onBack: () -> Unit,
    heroHeightPx: Int,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val thresholdPx = remember(heroHeightPx, density) {
        (heroHeightPx - with(density) { 120.dp.toPx() }).coerceAtLeast(0f)
    }
    val collapsed by remember(state, thresholdPx) {
        derivedStateOf {
            state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > thresholdPx
        }
    }
    val barAlpha by animateFloatAsState(
        targetValue = if (collapsed) 1f else 0f,
        animationSpec = tween(220),
        label = "detailTopBar"
    )
    val shape = RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp)
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val barHeight = 56.dp + statusTop
    Box(modifier = modifier.fillMaxWidth()) {
        if (isGlassTheme() && barAlpha > 0.001f) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(barHeight)
                    .graphicsLayer { alpha = barAlpha }
                    .glassSurface(
                        shape = shape,
                        strong = true,
                        radius = 20.dp,
                        shadow = false
                    )
                    .border(1.dp, Color.White.copy(alpha = 0.12f), shape)
            )
        }
        // Soft top scrim keeps the back arrow and status bar readable on bright art.
        if (!isGlassTheme()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(110.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent)
                        )
                    )
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(56.dp)
                .padding(start = 10.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DetailBackButton(onClick = onBack)
            Box(Modifier.weight(1f).padding(start = 6.dp)) {
                Text(
                    text = title,
                    modifier = Modifier.graphicsLayer { alpha = barAlpha },
                    color = MaterialTheme.colorScheme.onBackground,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** Wide filled Play button plus a circular Shuffle button. */
@Composable
fun DetailPlayButtons(
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    val glass = isGlassTheme()
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Button(
            onClick = onPlay,
            enabled = enabled,
            modifier = Modifier
                .weight(1f)
                .height(52.dp),
            shape = RoundedCornerShape(26.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            )
        ) {
            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(6.dp))
            Text("Play", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
        val shape = CircleShape
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(shape)
                .clickable(enabled = enabled, onClickLabel = "Shuffle", onClick = onShuffle),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .then(
                        if (glass) {
                            Modifier.glassSurface(
                                shape = shape,
                                strong = true,
                                radius = 50.dp
                            )
                        } else {
                            Modifier
                                .clip(shape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shuffle,
                    contentDescription = "Shuffle",
                    tint = if (enabled) MaterialTheme.colorScheme.onBackground
                    else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.38f),
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

/** Section title with an optional trailing action (Show more, Try again). */
@Composable
fun SectionHeading(
    title: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (action != null) action()
    }
}

/** Small animated equalizer. It stops when the song is paused. */
@Composable
fun PlayingEqualizer(
    playing: Boolean,
    tint: Color,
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
                color = tint,
                topLeft = Offset(i * (barW + gap), size.height - h),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f)
            )
        }
    }
}

/** Shared "more" menu for songs: Play next and Add to queue. */
@Composable
fun TrackOptionsMenu(
    track: Track,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val playback = remember { PlaybackManager.get(context) }
    var menuOpen by remember { mutableStateOf(false) }
    val addToQueue: (Boolean) -> Unit = { next ->
        if (JamManager.isGuest()) {
            JamManager.requestAdd(track, next = next)
        } else {
            playback.addToQueue(track, next = next)
        }
    }
    val glass = isGlassTheme()
    val album = LocalAlbumColors.current
    val itemText = if (glass) Color.White else MaterialTheme.colorScheme.onSurface
    Box(modifier, contentAlignment = Alignment.Center) {
        IconButton(
            onClick = { menuOpen = true },
            modifier = Modifier.size(48.dp)
        ) {
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = "More options",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
        }
        DropdownMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
            containerColor = if (glass) album.gradientBottom.copy(alpha = 0.96f)
            else MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            DropdownMenuItem(
                text = { Text("Play next", color = itemText) },
                onClick = {
                    menuOpen = false
                    addToQueue(true)
                }
            )
            DropdownMenuItem(
                text = { Text("Add to queue", color = itemText) },
                onClick = {
                    menuOpen = false
                    addToQueue(false)
                }
            )
        }
    }
}

/**
 * Shared flat search/result row. No card or border: 8dp vertical padding,
 * 16dp side margins and a soft rounded pressed highlight.
 * Songs use square 56dp art; artists use round 56dp art; videos use 112x63dp
 * art with a dark duration badge; current items use the accent and equalizer.
 */
@Composable
fun MediaResultRow(
    title: String,
    subtitle: String,
    thumbs: List<com.ytmrs.core.Thumb>,
    modifier: Modifier = Modifier,
    round: Boolean = false,
    video: Boolean = false,
    durationBadge: String? = null,
    isCurrent: Boolean = false,
    playing: Boolean = false,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null
) {
    val accent = LocalAlbumColors.current.accent
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val shape = RoundedCornerShape(12.dp)
    Box(modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(if (pressed) Color.White.copy(alpha = 0.08f) else Color.Transparent)
                .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (video) {
                Box(
                    modifier = Modifier
                        .size(width = 112.dp, height = 63.dp)
                        .clip(RoundedCornerShape(8.dp))
                ) {
                    ThumbImage(
                        thumbs = thumbs,
                        modifier = Modifier.fillMaxSize(),
                        minPx = 240,
                        cornerRadius = 8.dp
                    )
                    if (!durationBadge.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(4.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color.Black.copy(alpha = 0.80f))
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = durationBadge,
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }
                }
            } else {
                ThumbImage(
                    thumbs = thumbs,
                    modifier = Modifier.size(56.dp),
                    round = round,
                    minPx = 160,
                    cornerRadius = 8.dp
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isCurrent) {
                        PlayingEqualizer(playing = playing, tint = accent)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        text = title,
                        modifier = Modifier.weight(1f, fill = false),
                        color = if (isCurrent) accent else MaterialTheme.colorScheme.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        lineHeight = 19.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        color = Color.White.copy(alpha = 0.70f),
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (trailing != null) {
                Spacer(Modifier.width(4.dp))
                trailing()
            }
        }
    }
}

/** Plain song row for the artist Top songs list. No card, border or glass. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ArtistSongRow(
    track: Track,
    isCurrent: Boolean,
    playing: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val accent = LocalAlbumColors.current.accent
    val songMenu = rememberSongMenuState()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .songLongPress(songMenu, onClick)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ThumbImage(
            thumbs = track.thumbs,
            modifier = Modifier.size(52.dp),
            minPx = 120
        )
        Spacer(Modifier.width(12.dp))
        if (isCurrent) {
            PlayingEqualizer(playing = playing, tint = accent)
            Spacer(Modifier.width(8.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = displayTitle(track.title, context = track.album?.name),
                color = if (isCurrent) accent else MaterialTheme.colorScheme.onSurface,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val artists = track.artists.joinToString(", ") { it.name }
            if (artists.isNotBlank()) {
                Text(
                    text = artists,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        TrackOptionsMenu(track)
    }
    SongActionMenu(track = track, state = songMenu, containerColor = if (isGlassTheme()) LocalAlbumColors.current.gradientBottom.copy(alpha = 0.96f) else null)
}

/** Numbered album or playlist track row. No thumbnail, card or glass. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AlbumTrackRow(
    track: Track,
    number: Int,
    isCurrent: Boolean,
    playing: Boolean,
    pageTitle: String,
    primaryArtist: String? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = LocalAlbumColors.current.accent
    val songMenu = rememberSongMenuState()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(60.dp)
            .songLongPress(songMenu, onClick)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = number.toString(),
            modifier = Modifier.width(28.dp),
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.60f),
            fontSize = 14.sp,
            maxLines = 1
        )
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isCurrent) {
                    PlayingEqualizer(playing = playing, tint = accent)
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = displayTitle(track.title, context = pageTitle),
                    modifier = Modifier.weight(1f, fill = false),
                    color = if (isCurrent) accent else MaterialTheme.colorScheme.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            val featured = featuredArtists(track, primaryArtist)
            if (featured.isNotBlank()) {
                Text(
                    text = featured,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        formatDuration(track.duration)?.let { duration ->
            Spacer(Modifier.width(8.dp))
            Text(
                text = duration,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.60f),
                fontSize = 13.sp,
                maxLines = 1
            )
        }
    }
    SongActionMenu(track = track, state = songMenu, containerColor = if (isGlassTheme()) LocalAlbumColors.current.gradientBottom.copy(alpha = 0.96f) else null)
}

private fun featuredArtists(track: Track, primaryArtist: String?): String {
    val names = track.artists.map { it.name.trim() }.filter { it.isNotEmpty() }
    if (names.size <= 1) return ""
    val primary = primaryArtist?.trim().orEmpty()
    val others = if (primary.isNotEmpty()) {
        names.filter { !it.equals(primary, ignoreCase = true) }
    } else names
    return others.joinToString(", ")
}

/** Two-line description with More/Less only when the text overflows. */
@Composable
fun ExpandableBio(text: String, modifier: Modifier = Modifier) {
    var expanded by remember(text) { mutableStateOf(false) }
    var overflows by remember(text) { mutableStateOf(false) }
    Column(modifier) {
        Text(
            text = text,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.sp,
            lineHeight = 19.sp,
            maxLines = if (expanded) Int.MAX_VALUE else 2,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { result ->
                if (!expanded) overflows = result.hasVisualOverflow
            }
        )
        if (overflows || expanded) {
            Text(
                text = if (expanded) "Less" else "More",
                modifier = Modifier
                    .padding(top = 4.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClickLabel = if (expanded) "Show less" else "Show more") {
                        expanded = !expanded
                    }
                    .padding(horizontal = 2.dp, vertical = 4.dp),
                color = MaterialTheme.colorScheme.primary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

private val YEAR_REGEX = Regex("""\b(?:19|20)\d{2}\b""")
private val EP_REGEX = Regex("""\bEP\b""", RegexOption.IGNORE_CASE)

/** Release cover: 148dp cover with 12dp corners, title and year (or kind). */
@Composable
fun ReleaseCoverCard(
    card: Card,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val year = YEAR_REGEX.find(card.subtitle)?.value
    val label = year ?: when {
        card.subtitle.contains("Single", ignoreCase = true) -> "Single"
        EP_REGEX.containsMatchIn(card.subtitle) -> "EP"
        else -> null
    }
    Column(
        modifier = modifier
            .width(148.dp)
            .clickable(onClick = onClick)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp))
        ) {
            ThumbImage(
                thumbs = card.thumbs,
                modifier = Modifier.fillMaxSize(),
                minPx = 320,
                cornerRadius = 12.dp
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = card.title,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 18.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (!label.isNullOrBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = label,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                fontSize = 12.sp,
                lineHeight = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Horizontal row of release covers with 20dp side margins and no glass. */
@Composable
fun HorizontalCoverRow(
    cards: List<Card>,
    onOpen: (Target) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(cards) { card ->
            ReleaseCoverCard(
                card = card,
                onClick = { onOpen(card.target) }
            )
        }
    }
}

/** Small round icon used by detail menus (kept for future actions). */
@Composable
internal fun DetailIcon(
    imageVector: ImageVector,
    description: String,
    onClick: () -> Unit
) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
        Icon(
            imageVector = imageVector,
            contentDescription = description,
            modifier = Modifier.size(22.dp)
        )
    }
}
