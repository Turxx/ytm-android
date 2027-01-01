package com.ytmrs.android.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.ytmrs.core.Card
import com.ytmrs.core.Shelf
import com.ytmrs.core.ShelfKind
import com.ytmrs.core.Target
import com.ytmrs.core.Thumb
import com.ytmrs.core.Track

fun formatDuration(seconds: UInt?): String? {
    val total = seconds?.toInt() ?: return null
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

fun formatCount(count: ULong?): String? {
    val n = count?.toLong() ?: return null
    return when {
        n >= 1_000_000_000 -> "%.1fB".format(n / 1_000_000_000.0)
        n >= 1_000_000 -> "%.1fM".format(n / 1_000_000.0)
        n >= 1_000 -> "%.1fK".format(n / 1_000.0)
        else -> n.toString()
    }
}

fun formatExact(count: ULong?): String? =
    count?.let { "%,d".format(it.toLong()) }

/** Total time for a list of songs, for example "4h 25m". */
fun formatTotalDuration(seconds: Long): String {
    val total = seconds.coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    return if (h > 0) "${h}h ${m}m" else "${m}m"
}

/** Round avatar with the first letter on a color picked from the name. */
@Composable
fun InitialAvatar(
    name: String,
    modifier: Modifier = Modifier,
    textSize: TextUnit = 22.sp
) {
    val palette = listOf(
        Color(0xFF5B3A8E),
        Color(0xFF2E6F8E),
        Color(0xFF8E4B3A),
        Color(0xFF3A7D5C),
        Color(0xFF8E3A6A),
        Color(0xFF4B5B8E)
    )
    val base = palette[(name.hashCode() and 0x7fffffff) % palette.size]
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(base, base.copy(alpha = 0.55f)))),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = name.trim().take(1).uppercase().ifBlank { "?" },
            color = Color.White,
            fontSize = textSize,
            fontWeight = FontWeight.Bold
        )
    }
}

/** Smallest thumbnail whose square crop is at least [minPx] wide. */
fun thumbUrl(thumbs: List<Thumb>, minPx: Int = 240): String? {
    if (thumbs.isEmpty()) return null
    fun side(t: Thumb): Int {
        val w = t.width.toInt()
        val h = t.height.toInt()
        if (h <= 0) return w
        val ratio = w.toFloat() / h.toFloat()
        return when {
            ratio > 1.6f -> h
            ratio > 1.2f -> (h * 0.75f).toInt()
            else -> w
        }
    }
    return (thumbs.filter { side(it) >= minPx }.minByOrNull { side(it) }
        ?: thumbs.maxByOrNull { side(it) })?.url
}

private val THUMB_WH = Regex("""=w\d+-h\d+""")
private val THUMB_S = Regex("""=s\d+""")

/**
 * Largest thumbnail on the list, upgraded to 1080 px. YouTube Music lists
 * only 60 and 120 px sizes for songs, but the same image URL also serves a
 * bigger size when its size suffix is changed.
 */
fun thumbUrlHigh(thumbs: List<Thumb>): String? {
    val base = thumbUrl(thumbs, Int.MAX_VALUE) ?: return null
    return when {
        THUMB_WH.containsMatchIn(base) -> THUMB_WH.replace(base, "=w1080-h1080")
        THUMB_S.containsMatchIn(base) -> THUMB_S.replace(base, "=s1080")
        else -> base
    }
}

@Composable
fun ThumbImage(
    thumbs: List<Thumb>,
    modifier: Modifier = Modifier,
    round: Boolean = false,
    minPx: Int = 240,
    cornerRadius: Dp = 8.dp
) {
    val url = remember(thumbs, minPx) { thumbUrl(thumbs, minPx) }
    val shape = if (round) CircleShape else RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        color = MaterialTheme.colorScheme.onBackground,
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrackRow(
    track: Track,
    index: Int? = null,
    onClick: () -> Unit,
    glassRow: Boolean = false,
    flat: Boolean = false,
    modifier: Modifier = Modifier
) {
    val useGlass = (glassRow || isGlassTheme()) && !flat
    val shape = RoundedCornerShape(18.dp)
    val songMenu = rememberSongMenuState()
    Box(modifier.fillMaxWidth()) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (useGlass) Modifier.glassRow(shape) else Modifier)
            .songLongPress(songMenu, onClick)
            .padding(
                start = if (flat) 20.dp else if (useGlass) 10.dp else 16.dp,
                end = if (flat) 20.dp else if (useGlass) 12.dp else 16.dp,
                top = if (flat) 8.dp else if (useGlass) 8.dp else 6.dp,
                bottom = if (flat) 8.dp else if (useGlass) 8.dp else 6.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (index != null && !flat) {
            Text(
                text = index.toString(),
                modifier = Modifier.width(24.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp
            )
        }
        ThumbImage(track.thumbs, Modifier.size(if (flat) 52.dp else 48.dp), minPx = 120)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = track.title,
                    modifier = Modifier.weight(1f, fill = false),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = if (flat) 16.sp else 15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (track.explicit) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "E",
                        modifier = Modifier
                            .background(
                                MaterialTheme.colorScheme.surfaceVariant,
                                RoundedCornerShape(2.dp)
                            )
                            .padding(horizontal = 3.dp, vertical = 1.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 10.sp
                    )
                }
            }
            val artist = track.artists.joinToString(", ") { it.name }
            val detail = listOfNotNull(
                artist.takeIf { it.isNotBlank() },
                track.album?.name
            ).joinToString(" • ")
            if (detail.isNotBlank()) {
                Text(
                    text = detail,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp
            )
        }
    }
    SongActionMenu(track = track, state = songMenu)
    }
}

@Composable
fun CardItem(
    card: Card,
    modifier: Modifier = Modifier,
    glassCard: Boolean = true,
    onClick: () -> Unit
) {
    val glass = glassCard && isGlassTheme()
    val shape = RoundedCornerShape(20.dp)
    val songTarget = (card.target as? Target.Song)?.v1
    val songMenu = rememberSongMenuState()
    Box(modifier) {
    Column(
        modifier = Modifier
            .then(if (glass) Modifier.glassRow(shape, strong = true) else Modifier)
            .then(
                if (songTarget != null) Modifier.songLongPress(songMenu, onClick)
                else Modifier.clickable(onClick = onClick)
            )
            .padding(if (glass) 8.dp else 0.dp)
    ) {
        ThumbImage(
            thumbs = card.thumbs,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
            round = card.round,
            minPx = 320
        )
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
        if (card.subtitle.isNotBlank()) {
            Text(
                text = card.subtitle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
    if (songTarget != null) {
        SongActionMenu(track = songTarget, state = songMenu)
    }
    }
}

@Composable
fun CardRow(
    cards: List<Card>,
    onOpen: (com.ytmrs.core.Target) -> Unit,
    modifier: Modifier = Modifier,
    cardWidth: Dp = 148.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp),
    glassCards: Boolean = true
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(cards) { card ->
            CardItem(
                card = card,
                modifier = Modifier.width(cardWidth),
                glassCard = glassCards,
                onClick = { onOpen(card.target) }
            )
        }
    }
}

@Composable
fun BigSongCard(
    track: Track,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val glass = isGlassTheme()
    val shape = RoundedCornerShape(20.dp)
    val songMenu = rememberSongMenuState()
    Box(modifier.width(176.dp)) {
    Column(
        modifier = Modifier
            .width(176.dp)
            .then(if (glass) Modifier.glassRow(shape, strong = true) else Modifier)
            .songLongPress(songMenu, onClick)
            .padding(if (glass) 8.dp else 0.dp)
    ) {
        ThumbImage(
            thumbs = track.thumbs,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp)),
            minPx = 320
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = track.title,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 19.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        val artists = track.artists.joinToString(", ") { it.name }
        if (artists.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = artists,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
    SongActionMenu(track = track, state = songMenu)
    }
}

@Composable
fun ShelfBlock(
    shelf: Shelf,
    onOpen: (com.ytmrs.core.Target) -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    largeSongs: Boolean = false
) {
    Column(Modifier.fillMaxWidth()) {
        shelf.strapline?.let { strap ->
            Text(
                text = strap.uppercase(),
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.sp,
                letterSpacing = 1.sp
            )
        }
        SectionTitle(shelf.title)
        when (val kind = shelf.kind) {
            is ShelfKind.Cards -> CardRow(kind.cards, onOpen)
            is ShelfKind.Songs -> {
                if (largeSongs) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        itemsIndexed(kind.tracks) { i, track ->
                            BigSongCard(track, onClick = { onPlay(kind.tracks, i) })
                        }
                    }
                } else {
                    Column {
                        kind.tracks.forEachIndexed { i, track ->
                            TrackRow(track, index = i + 1, onClick = { onPlay(kind.tracks, i) })
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
fun CardGrid(
    cards: List<Card>,
    onOpen: (com.ytmrs.core.Target) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        cards.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                pair.forEach { card ->
                    CardItem(
                        card = card,
                        modifier = Modifier.weight(1f),
                        onClick = { onOpen(card.target) }
                    )
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun LoadingBox(modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
fun ErrorBox(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = message,
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(12.dp))
        Button(onClick = onRetry) { Text("Try again") }
    }
}

@Composable
fun MoreButton(loading: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(24.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.primary
            )
        } else {
            TextButton(onClick = onClick) { Text("Load more") }
        }
    }
}
