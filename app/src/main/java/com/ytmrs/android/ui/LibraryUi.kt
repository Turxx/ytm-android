package com.ytmrs.android.ui

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.lerp
import coil.compose.AsyncImage
import com.ytmrs.android.CoreClient
import com.ytmrs.android.downloads.DownloadManager
import com.ytmrs.android.jam.JamManager
import com.ytmrs.android.playback.PlaybackManager
import com.ytmrs.android.transfer.ImportedPlaylists
import com.ytmrs.core.Target
import com.ytmrs.core.Thumb
import com.ytmrs.core.Track
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.pow

/** Palette colors used by the current Library page. */
val LocalLibraryColors = compositionLocalOf { defaultAlbumColors(AppThemeStyle.GLASS) }

private fun channelLum(v: Float): Float =
    if (v <= 0.03928f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)

private fun relativeLuminance(c: Color): Float =
    0.2126f * channelLum(c.red) + 0.7152f * channelLum(c.green) + 0.0722f * channelLum(c.blue)

fun contrastRatio(a: Color, b: Color): Float {
    val la = relativeLuminance(a)
    val lb = relativeLuminance(b)
    val hi = maxOf(la, lb)
    val lo = minOf(la, lb)
    return (hi + 0.05f) / (lo + 0.05f)
}

/** Accent for text and icons on [background], with at least 4.5:1 contrast. */
fun readableAccent(fg: Color, background: Color): Color = when {
    contrastRatio(fg, background) >= 4.5f -> fg
    contrastRatio(Color.White, background) >= 4.5f -> Color.White
    else -> Color(0xFF141018)
}

/** Accent for text on the page backdrop. */
@Composable
fun libraryTextAccent(): Color {
    val c = LocalLibraryColors.current
    val bg = if (isGlassTheme()) Color(0xFF16121E) else c.gradientMid
    return readableAccent(c.accent, bg)
}

fun formatBytes(bytes: Long): String {
    val b = bytes.coerceAtLeast(0L)
    return when {
        b >= 1_000_000_000L -> String.format(Locale.US, "%.1f GB", b / 1_000_000_000.0)
        b >= 1_000_000L -> String.format(Locale.US, "%.1f MB", b / 1_000_000.0)
        b >= 1_000L -> String.format(Locale.US, "%.0f KB", b / 1_000.0)
        else -> "$b B"
    }
}

/**
 * Colors for a Library page. Classic uses the app theme colours.
 * Glass follows the song artwork (or the fixed theme colour) for the backdrop.
 */
@Composable
fun rememberLibraryColors(pageThumbs: List<Thumb>? = null): AlbumColors {
    if (!isGlassTheme()) return LocalAlbumColors.current
    val custom = LocalCustomThemeColors.current
    val themeColors = LocalAlbumColors.current
    val currentThumbs = LocalCurrentTrack.current?.thumbs.orEmpty()
    val sourceThumbs = pageThumbs ?: currentThumbs
    val loaded = rememberThumbAlbumColors(sourceThumbs, !custom && sourceThumbs.isNotEmpty())
    val target = if (custom) themeColors else (loaded ?: defaultAlbumColors(AppThemeStyle.GLASS))
    return animateAlbumColors(target, 500)
}

/**
 * Glass Library backdrop: blurred cover art under a palette tint.
 * Classic draws nothing and uses the normal app background.
 */
@Composable
fun LibraryBackdrop(
    colors: AlbumColors,
    pageThumbs: List<Thumb>? = null,
    modifier: Modifier = Modifier
) {
    val glass = isGlassTheme()
    if (!glass) return
    val context = LocalContext.current
    val playback = remember { PlaybackManager.get(context) }
    val currentThumbs = LocalCurrentTrack.current?.thumbs.orEmpty()
    val sourceThumbs = pageThumbs ?: currentThumbs
    val url = remember(sourceThumbs) { thumbUrlHigh(sourceThumbs) ?: thumbUrl(sourceThumbs, 480) }
    val dynamic = remember { DynamicBackgroundPrefs.enabled(context) }
    Box(
        modifier.fillMaxSize()
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && url != null) {
            if (dynamic) {
                DynamicBackground(
                    thumbs = sourceThumbs,
                    playing = playback.state.playing,
                    modifier = Modifier.fillMaxSize(),
                    glass = true,
                    tint = colors,
                    artAlpha = 0.88f,
                    overlayTop = 0.42f,
                    overlayMid = 0.36f,
                    overlayBottom = 0.68f
                )
            } else {
                Crossfade(targetState = url, animationSpec = tween(500), label = "libraryBackdrop") { art ->
                    AsyncImage(
                        model = art,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .blur(40.dp)
                            .scale(1.15f)
                    )
                }
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            listOf(
                                colors.gradientTop.copy(alpha = 0.42f),
                                colors.gradientMid.copy(alpha = 0.36f),
                                colors.gradientBottom.copy(alpha = 0.68f)
                            )
                        )
                    )
                )
            }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Black.copy(alpha = 0.26f),
                            Color.Black.copy(alpha = 0.08f),
                            Color.Black.copy(alpha = 0.34f)
                        )
                    )
                )
            )
        } else {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to colors.gradientTop,
                        0.5f to colors.gradientMid,
                        1f to colors.gradientBottom
                    )
                )
            )
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.20f)))
        }
    }
}

/** Solid card color for Classic: official surfaces for a fixed theme colour, artwork tint otherwise. */
@Composable
fun libraryCardColor(strong: Boolean = false): Color {
    // Classic uses the official dark cards, same as the rest of the app.
    if (!isGlassTheme()) {
        return if (strong) MaterialTheme.colorScheme.surfaceContainerHighest
        else MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val c = LocalLibraryColors.current
    val base = lerp(c.gradientMid, c.gradientTop, 0.45f)
    return lerp(base, Color.White, if (strong) 0.12f else 0.07f)
}

/** Card surface: translucent glass in Glass, solid tinted card in Classic. */
@Composable
fun Modifier.libraryCard(
    shape: Shape = RoundedCornerShape(20.dp),
    strong: Boolean = false,
    blur: Boolean = false,
    shadow: Boolean = false
): Modifier {
    // Classic: no card box, like the artist page rows over the app background.
    if (!isGlassTheme()) return this
    val colors = LocalLibraryColors.current
    val tint = lerp(Color.White, colors.surfaceTint, 0.35f)
    return this.glassSurface(
        shape = shape,
        tint = tint,
        strong = strong,
        radius = 20.dp,
        blur = blur,
        shadow = shadow && blur
    )
}

/** Bottom padding for Library lists: both bottom bars, system inset and 16dp. */
@Composable
fun libraryBottomPadding(): Dp =
    if (isGlassTheme()) LocalTabBottomReserved.current + 16.dp else 16.dp

/** Square or round artwork with a music note when the song has no cover. */
@Composable
fun LibArt(
    thumbs: List<Thumb>,
    modifier: Modifier = Modifier,
    round: Boolean = false,
    minPx: Int = 160,
    cornerRadius: Dp = 8.dp,
    iconSize: Dp = 22.dp
) {
    val url = remember(thumbs, minPx) { thumbUrl(thumbs, minPx) }
    val shape = if (round) CircleShape else RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .clip(shape)
            .background(Color.White.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center
    ) {
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Default.MusicNote,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.72f),
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

@Composable
private fun CoverCell(thumbs: List<Thumb>?, modifier: Modifier = Modifier) {
    if (thumbs.isNullOrEmpty()) {
        Box(
            modifier = modifier.background(Color.White.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.MusicNote,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.60f),
                modifier = Modifier.size(16.dp)
            )
        }
    } else {
        LibArt(thumbs, modifier, minPx = 120, cornerRadius = 2.dp, iconSize = 16.dp)
    }
}

/** Up to four covers in a 2x2 collage. One cover fills the whole space. */
@Composable
fun CoverCollage(
    thumbs: List<Thumb>,
    modifier: Modifier = Modifier,
    corner: Dp = 12.dp
) {
    val shape = RoundedCornerShape(corner)
    Box(
        modifier = modifier
            .clip(shape)
            .background(Color.White.copy(alpha = 0.10f)),
        contentAlignment = Alignment.Center
    ) {
        when {
            thumbs.isEmpty() -> Icon(
                imageVector = Icons.Default.MusicNote,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.72f),
                modifier = Modifier.size(28.dp)
            )
            thumbs.size == 1 -> LibArt(thumbs, Modifier.fillMaxSize(), minPx = 240, cornerRadius = corner)
            else -> Column(
                Modifier.fillMaxSize().padding(1.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    CoverCell(listOf(thumbs[0]), Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(3.dp)))
                    CoverCell(listOf(thumbs[1]), Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(3.dp)))
                }
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    CoverCell(listOf(thumbs.getOrElse(2) { thumbs[0] }), Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(3.dp)))
                    CoverCell(listOf(thumbs.getOrElse(3) { thumbs[1] }), Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(3.dp)))
                }
            }
        }
    }
}

/** Add to queue, or ask the host in a Listen Together room. */
fun addToQueueOrAsk(playback: PlaybackManager, track: Track, next: Boolean) {
    if (JamManager.isGuest()) {
        JamManager.requestAdd(track, next = next)
    } else {
        playback.addToQueue(track, next = next)
    }
}

/** Flat song row: 56dp art, title, artist, duration, overflow menu, playing highlight. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibSongRow(
    track: Track,
    isCurrent: Boolean,
    playing: Boolean,
    accountVm: AccountViewModel,
    source: LibSource,
    onOpen: (Target) -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    selectionMode: Boolean = false,
    showDownloadedTick: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onRemoveDownload: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val playback = remember { PlaybackManager.get(context) }
    val scope = rememberCoroutineScope()
    val glass = isGlassTheme()
    val accent = libraryTextAccent()
    val cardBg = if (glass) Color(0xFF16121E) else libraryCardColor(false)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val menuText = if (glass) Color.White else MaterialTheme.colorScheme.onSurface
    val artist = track.artists.joinToString(", ") { it.name }
    val duration = formatDuration(track.duration)
    var menuOpen by remember { mutableStateOf(false) }
    val songMenu = rememberSongMenuState()

    Box(modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(
                    when {
                        selected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)
                        pressed -> Color.White.copy(alpha = 0.08f)
                        else -> Color.Transparent
                    }
                )
                .songLongPress(songMenu, interaction, null, onClick)
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectionMode) {
                Checkbox(checked = selected, onCheckedChange = { onClick() })
                Spacer(Modifier.width(4.dp))
            }
            LibArt(track.thumbs, Modifier.size(56.dp), minPx = 160, cornerRadius = 8.dp, iconSize = 24.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isCurrent) {
                        PlayingEqualizer(playing = playing, tint = accent)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        text = track.title,
                        modifier = Modifier.weight(1f, fill = false),
                        color = if (isCurrent) accent else Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        lineHeight = 19.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val album = track.album?.name.orEmpty()
                Text(
                    text = listOfNotNull(
                        artist.takeIf { it.isNotBlank() },
                        album.takeIf { it.isNotBlank() },
                        duration
                    ).joinToString(" · "),
                    color = Color.White.copy(alpha = 0.70f),
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (showDownloadedTick) {
                Icon(
                    imageVector = Icons.Default.DownloadDone,
                    contentDescription = "Downloaded",
                    tint = Color.White.copy(alpha = 0.75f),
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(2.dp))
            }
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(44.dp)) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "More options",
                        tint = Color.White.copy(alpha = 0.86f),
                        modifier = Modifier.size(22.dp)
                    )
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    containerColor = if (glass) LocalLibraryColors.current.gradientBottom.copy(alpha = 0.97f)
                    else MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    DropdownMenuItem(
                        text = { Text("Play next", color = menuText) },
                        onClick = {
                            menuOpen = false
                            addToQueueOrAsk(playback, track, next = true)
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Add to queue", color = menuText) },
                        onClick = {
                            menuOpen = false
                            addToQueueOrAsk(playback, track, next = false)
                        }
                    )
                    val artistLink = track.artists.firstOrNull { !it.id.isNullOrBlank() }
                    if (artistLink?.id != null) {
                        DropdownMenuItem(
                            text = { Text("Go to artist", color = menuText) },
                            onClick = {
                                menuOpen = false
                                onOpen(Target.Artist(artistLink.id!!))
                            }
                        )
                    }
                    track.album?.id?.takeIf { it.isNotBlank() }?.let { albumId ->
                        DropdownMenuItem(
                            text = { Text("Go to album", color = menuText) },
                            onClick = {
                                menuOpen = false
                                onOpen(Target.Album(albumId))
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Favorite", color = menuText) },
                        onClick = {
                            menuOpen = false
                            scope.launch {
                                try {
                                    CoreClient.io { like(track.id, true) }
                                    CoreClient.persistSession()
                                    accountVm.notice("Added \"${track.title}\" to liked songs")
                                } catch (e: Exception) {
                                    accountVm.notice(e.message ?: "Could not save favorite")
                                }
                            }
                        }
                    )
                    val downloaded = DownloadManager.isDownloaded(context, track.id)
                    if (!downloaded) {
                        DropdownMenuItem(
                            text = { Text("Download", color = menuText) },
                            onClick = {
                                menuOpen = false
                                DownloadManager.download(context, track)
                            }
                        )
                    }
                    if (downloaded && onRemoveDownload != null) {
                        DropdownMenuItem(
                            text = { Text("Remove download", color = menuText) },
                            onClick = {
                                menuOpen = false
                                onRemoveDownload()
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Share", color = menuText) },
                        onClick = {
                            menuOpen = false
                            shareTrack(context, track)
                        }
                    )
                }
                SongActionMenu(
                    track = track,
                    state = songMenu,
                    onSelect = onLongClick,
                    containerColor = if (glass) LocalLibraryColors.current.gradientBottom.copy(alpha = 0.97f)
                    else MaterialTheme.colorScheme.surfaceContainerHigh
                )
            }
        }
    }
}

/** Playlist card: same look for saved, local-folder and YouTube Music playlists. */
@Composable
fun LibPlaylistCard(
    entry: LibPlaylistEntry,
    onOpenTarget: (Target) -> Unit,
    onOpenPlaylist: (LibraryPlaylistRef) -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    onRemoved: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val glass = isGlassTheme()
    val menuText = if (glass) Color.White else MaterialTheme.colorScheme.onSurface
    var menuOpen by remember { mutableStateOf(false) }
    val open: () -> Unit = {
        val ref = entry.ref
        val target = entry.target
        when {
            ref != null -> onOpenPlaylist(ref)
            target != null -> onOpenTarget(target)
            entry.tracks.isNotEmpty() -> onPlay(entry.tracks, 0)
        }
    }
    Box(modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .libraryCard(RoundedCornerShape(18.dp))
                .clickable(onClick = open)
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LibArt(
                thumbs = entry.thumbs.take(1),
                modifier = Modifier.size(56.dp),
                minPx = 160,
                cornerRadius = 10.dp,
                iconSize = 24.dp
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = entry.title,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = entry.subtitle,
                    color = Color.White.copy(alpha = 0.70f),
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(44.dp)) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "Playlist options",
                        tint = Color.White.copy(alpha = 0.86f),
                        modifier = Modifier.size(22.dp)
                    )
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    containerColor = if (glass) LocalLibraryColors.current.gradientBottom.copy(alpha = 0.97f)
                    else MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    if (entry.ref != null || entry.target != null) {
                        DropdownMenuItem(
                            text = { Text("Open", color = menuText) },
                            onClick = {
                                menuOpen = false
                                open()
                            }
                        )
                    }
                    if (entry.tracks.isNotEmpty()) {
                        DropdownMenuItem(
                            text = { Text("Play", color = menuText) },
                            onClick = {
                                menuOpen = false
                                onPlay(entry.tracks, 0)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Shuffle", color = menuText) },
                            onClick = {
                                menuOpen = false
                                onPlay(entry.tracks.shuffled(), 0)
                            }
                        )
                    }
                    entry.importedCreatedAt?.let { createdAt ->
                        DropdownMenuItem(
                            text = { Text("Remove playlist", color = menuText) },
                            onClick = {
                                menuOpen = false
                                ImportedPlaylists.remove(context, createdAt)
                                onRemoved()
                            }
                        )
                    }
                }
            }
        }
    }
}

/** Album card for the 2-column grid. */
@Composable
fun LibAlbumCard(
    entry: LibAlbumEntry,
    onOpenTarget: (Target) -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val open: () -> Unit = {
        val target = entry.target
        if (entry.tracks.isNotEmpty()) onPlay(entry.tracks, 0)
        else if (target != null) onOpenTarget(target)
    }
    Column(
        modifier = modifier
            .libraryCard(RoundedCornerShape(18.dp))
            .clickable(onClick = open)
            .padding(8.dp)
    ) {
        LibArt(
            thumbs = entry.thumbs.take(1),
            modifier = Modifier.fillMaxWidth().aspectRatio(1f),
            minPx = 320,
            cornerRadius = 12.dp,
            iconSize = 30.dp
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = entry.title,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = entry.subtitle,
            color = Color.White.copy(alpha = 0.70f),
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Artist row with a round image. */
@Composable
fun LibArtistRow(
    entry: LibArtistEntry,
    onOpenTarget: (Target) -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val open: () -> Unit = {
        val target = entry.target
        if (target != null) onOpenTarget(target)
        else if (entry.tracks.isNotEmpty()) onPlay(entry.tracks, 0)
    }
    Box(modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .libraryCard(RoundedCornerShape(18.dp))
                .clickable(onClick = open)
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LibArt(
                thumbs = entry.thumbs.take(1),
                modifier = Modifier.size(56.dp),
                round = true,
                minPx = 160,
                iconSize = 22.dp
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = entry.title,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (entry.subtitle.isNotBlank()) {
                    Text(
                        text = entry.subtitle,
                        color = Color.White.copy(alpha = 0.70f),
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/** Empty state: says what is missing and gives one action. No Play or Shuffle. */
@Composable
fun LibEmptyState(
    icon: ImageVector,
    title: String,
    body: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.70f),
            modifier = Modifier.size(48.dp)
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = title,
            color = Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
        if (!body.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = body,
                color = Color.White.copy(alpha = 0.72f),
                fontSize = 13.sp,
                lineHeight = 18.sp,
                textAlign = TextAlign.Center
            )
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = onAction,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(
                    containerColor = LocalLibraryColors.current.accent,
                    contentColor = LocalLibraryColors.current.onAccent
                )
            ) {
                Text(actionLabel, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Static loading placeholders with the same shape as the real rows. */
@Composable
fun LibPlaceholderList(rows: Int = 7, modifier: Modifier = Modifier) {
    val block = Color.White.copy(alpha = 0.12f)
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        repeat(rows) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).background(block))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Box(Modifier.fillMaxWidth(0.62f).height(14.dp).clip(RoundedCornerShape(6.dp)).background(block))
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.fillMaxWidth(0.40f).height(11.dp).clip(RoundedCornerShape(6.dp)).background(block))
                }
            }
        }
    }
}

@Composable
fun LibPlaceholderGrid(modifier: Modifier = Modifier) {
    val block = Color.White.copy(alpha = 0.12f)
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        repeat(3) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                repeat(2) {
                    Column(Modifier.weight(1f)) {
                        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp)).background(block))
                        Spacer(Modifier.height(8.dp))
                        Box(Modifier.fillMaxWidth(0.75f).height(12.dp).clip(RoundedCornerShape(6.dp)).background(block))
                    }
                }
            }
        }
    }
}

/** Small sign-in banner shown above saved playlists on the YouTube Music page. */
@Composable
fun LibSignInBanner(
    busy: Boolean,
    onSignIn: () -> Unit,
    onPasteCookies: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .libraryCard(RoundedCornerShape(18.dp))
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.AccountCircle,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.85f),
                modifier = Modifier.size(28.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = "Sign in to see your YouTube Music library here. Your saved playlists stay on this phone.",
                color = Color.White.copy(alpha = 0.88f),
                fontSize = 13.sp,
                lineHeight = 18.sp
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onSignIn,
                enabled = !busy,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(
                    containerColor = LocalLibraryColors.current.accent,
                    contentColor = LocalLibraryColors.current.onAccent
                )
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = LocalLibraryColors.current.onAccent
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Signing in…", fontWeight = FontWeight.SemiBold)
                } else {
                    Text("Sign in", fontWeight = FontWeight.SemiBold)
                }
            }
            TextButton(onClick = onPasteCookies, enabled = !busy) {
                Text("Use cookies from a browser", color = Color.White.copy(alpha = 0.86f))
            }
        }
    }
}

/** Circular progress shown on rows or cards when needed. */
@Composable
fun LibSpinner(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(22.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(
            modifier = Modifier.size(26.dp),
            strokeWidth = 2.5.dp,
            color = LocalLibraryColors.current.accent
        )
    }
}

internal fun shareTrack(context: Context, track: Track) {
    val link = "https://music.youtube.com/watch?v=${track.id}"
    val artists = track.artists.joinToString(", ") { it.name }
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, track.title)
        putExtra(Intent.EXTRA_TEXT, "${track.title} - $artists\n$link")
    }
    runCatching { context.startActivity(Intent.createChooser(send, "Share song")) }
}

/** Default content padding for section pages. */
@Composable
fun libraryListPadding(): PaddingValues = PaddingValues(bottom = libraryBottomPadding())
