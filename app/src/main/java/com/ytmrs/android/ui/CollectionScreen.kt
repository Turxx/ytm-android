package com.ytmrs.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ytmrs.android.CoreClient
import com.ytmrs.android.playback.PlaybackManager
import com.ytmrs.core.Collection
import com.ytmrs.core.Link
import com.ytmrs.core.ReleaseShelf
import com.ytmrs.core.Target
import com.ytmrs.core.Track

private sealed interface MoreByState {
    data object Loading : MoreByState
    data class Loaded(val shelves: List<ReleaseShelf>) : MoreByState
    data object Failed : MoreByState
}

@Composable
fun CollectionScreen(
    id: String,
    isAlbum: Boolean,
    onBack: () -> Unit,
    onOpen: (Target) -> Unit,
    onPlay: (List<Track>, Int) -> Unit
) {
    var state by remember(id) { mutableStateOf<LoadState<Collection>>(LoadState.Loading) }
    var retry by remember(id) { mutableIntStateOf(0) }

    LaunchedEffect(id, retry) {
        state = LoadState.Loading
        state = try {
            val page = CoreClient.io { if (isAlbum) album(id) else playlist(id) }
            LoadState.Ready(page)
        } catch (e: Exception) {
            LoadState.Failed(e.message ?: "Could not load this page")
        }
    }

    val ready = state is LoadState.Ready
    DisposableEffect(ready) {
        if (!ready) DetailHeroVisibility.visible = false
        onDispose { }
    }

    when (val s = state) {
        is LoadState.Loading -> Box(Modifier.fillMaxSize()) {
            LoadingBox(Modifier.align(Alignment.Center))
            CollapsingDetailTopBar(
                state = rememberLazyListState(),
                title = if (isAlbum) "Album" else "Playlist",
                onBack = onBack,
                heroHeightPx = 0,
                modifier = Modifier.align(Alignment.TopCenter)
            )
        }
        is LoadState.Failed -> Box(Modifier.fillMaxSize()) {
            Box(Modifier.align(Alignment.Center)) {
                ErrorBox(s.message) { retry++ }
            }
            CollapsingDetailTopBar(
                state = rememberLazyListState(),
                title = if (isAlbum) "Album" else "Playlist",
                onBack = onBack,
                heroHeightPx = 0,
                modifier = Modifier.align(Alignment.TopCenter)
            )
        }
        is LoadState.Ready -> CollectionContent(
            page = s.value,
            onBack = onBack,
            onOpen = onOpen,
            onPlay = onPlay
        )
    }
}

@Composable
private fun CollectionContent(
    page: Collection,
    onBack: () -> Unit,
    onOpen: (Target) -> Unit,
    onPlay: (List<Track>, Int) -> Unit
) {
    if (!page.isAlbum) {
        PlaylistArtistStyleContent(
            page = page,
            onBack = onBack,
            onOpen = onOpen,
            onPlay = onPlay
        )
        return
    }
    val context = LocalContext.current
    val playback = remember { PlaybackManager.get(context) }
    val currentId by remember { derivedStateOf { playback.state.current?.id } }
    val isPlaying by remember {
        derivedStateOf { playback.state.playing && !playback.state.buffering }
    }
    val listState = remember(page.id) { LazyListState() }
    var headerHeightPx by remember(page.id) { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val heroVisible by remember(listState, density) {
        derivedStateOf {
            listState.firstVisibleItemIndex == 0 &&
                listState.firstVisibleItemScrollOffset < with(density) { 12.dp.toPx() }
        }
    }
    LaunchedEffect(heroVisible) { DetailHeroVisibility.visible = heroVisible }
    DisposableEffect(Unit) { onDispose { DetailHeroVisibility.visible = true } }

    val fallback = LocalAlbumColors.current
    val adaptive = LocalAdaptiveColorsActive.current
    val customColors = LocalCustomThemeColors.current
    val loaded = rememberThumbAlbumColors(page.thumbs, adaptive && !customColors)
    val headerColors = animateAlbumColors(loaded ?: fallback)
    val background = MaterialTheme.colorScheme.background
    val headerBrush = Brush.verticalGradient(
        0f to headerColors.gradientTop,
        0.55f to headerColors.gradientMid,
        1f to background
    )

    val moreArtist = if (page.isAlbum) {
        page.artists.firstOrNull { !it.id.isNullOrBlank() }
    } else null
    var moreBy by remember(page.id) { mutableStateOf<MoreByState>(MoreByState.Loading) }
    if (moreArtist != null) {
        val artistId = moreArtist.id.orEmpty()
        LaunchedEffect(page.id, artistId) {
            moreBy = MoreByState.Loading
            moreBy = try {
                val artistPage = CoreClient.io { artist(artistId) }
                val shelves = artistPage.releases.filter { it.cards.isNotEmpty() }.take(2)
                MoreByState.Loaded(shelves)
            } catch (_: Exception) {
                MoreByState.Failed
            }
        }
    }

    val primaryArtist = page.artists.firstOrNull { it.name.isNotBlank() }?.name

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize()
        ) {
            item(key = "header") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(headerBrush)
                        .onSizeChanged { headerHeightPx = it.height }
                ) {
                    Spacer(
                        Modifier.height(
                            WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                        )
                    )
                    AlbumHeader(page = page, onOpen = onOpen)
                }
            }
            item(key = "actions") {
                DetailPlayButtons(
                    onPlay = { if (page.tracks.isNotEmpty()) onPlay(page.tracks, 0) },
                    onShuffle = { if (page.tracks.isNotEmpty()) onPlay(page.tracks.shuffled(), 0) },
                    enabled = page.tracks.isNotEmpty(),
                    modifier = Modifier
                        .padding(horizontal = 20.dp)
                        .padding(top = 20.dp)
                )
            }
            item(key = "tracks-title") {
                SectionHeading(
                    title = "Tracks",
                    modifier = Modifier
                        .padding(horizontal = 20.dp)
                        .padding(top = 24.dp)
                )
            }
            itemsIndexed(
                items = page.tracks,
                key = { index, track -> "track-$index-${track.id}" }
            ) { index, track ->
                val number = (track.trackNr?.toInt() ?: 0).takeIf { it > 0 } ?: (index + 1)
                AlbumTrackRow(
                    track = track,
                    number = number,
                    isCurrent = currentId == track.id,
                    playing = isPlaying,
                    pageTitle = page.title,
                    primaryArtist = primaryArtist,
                    onClick = { onPlay(page.tracks, index) }
                )
            }
            if (moreArtist != null && moreBy !is MoreByState.Loading) {
                item(key = "more-artist") {
                    MoreByArtist(
                        artist = moreArtist,
                        state = moreBy,
                        onOpen = onOpen
                    )
                }
            }
            item(key = "bottom") {
                Spacer(Modifier.height(detailBottomInset()))
            }
        }
        CollapsingDetailTopBar(
            state = listState,
            title = page.title,
            onBack = onBack,
            heroHeightPx = headerHeightPx,
            modifier = Modifier.align(Alignment.TopCenter)
        )
    }
}

/** Playlist page with the same design as the artist page. */
@Composable
private fun PlaylistArtistStyleContent(
    page: Collection,
    onBack: () -> Unit,
    onOpen: (Target) -> Unit,
    onPlay: (List<Track>, Int) -> Unit
) {
    val context = LocalContext.current
    val playback = remember { PlaybackManager.get(context) }
    val currentId by remember { derivedStateOf { playback.state.current?.id } }
    val isPlaying by remember {
        derivedStateOf { playback.state.playing && !playback.state.buffering }
    }
    val listState = remember(page.id) { LazyListState() }
    val density = LocalDensity.current
    val heroHeight: Dp = if (page.thumbs.isNotEmpty()) 360.dp else 300.dp
    val heroHeightPx = remember(heroHeight, density) { with(density) { heroHeight.roundToPx() } }
    val heroVisible by remember(listState, density) {
        derivedStateOf {
            listState.firstVisibleItemIndex == 0 &&
                listState.firstVisibleItemScrollOffset < with(density) { 12.dp.toPx() }
        }
    }
    LaunchedEffect(heroVisible) { DetailHeroVisibility.visible = heroVisible }
    DisposableEffect(Unit) { onDispose { DetailHeroVisibility.visible = true } }

    val stats = playlistMeta(page)
    val description = page.description

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize()
        ) {
            item(key = "hero") {
                DetailHero(title = page.title, thumbs = page.thumbs, height = heroHeight)
            }
            if (stats.isNotBlank()) {
                item(key = "stats") {
                    Text(
                        text = stats,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 20.dp, top = 16.dp),
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.72f),
                        fontSize = 14.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            item(key = "actions") {
                DetailPlayButtons(
                    onPlay = { if (page.tracks.isNotEmpty()) onPlay(page.tracks, 0) },
                    onShuffle = { if (page.tracks.isNotEmpty()) onPlay(page.tracks.shuffled(), 0) },
                    enabled = page.tracks.isNotEmpty(),
                    modifier = Modifier
                        .padding(horizontal = 20.dp)
                        .padding(top = if (stats.isNotBlank()) 24.dp else 20.dp)
                )
            }
            if (!description.isNullOrBlank()) {
                item(key = "bio") {
                    ExpandableBio(
                        text = description,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                            .padding(top = 20.dp)
                    )
                }
            }
            if (page.tracks.isNotEmpty()) {
                item(key = "songs-title") {
                    SectionHeading(
                        title = "Songs",
                        modifier = Modifier
                            .padding(horizontal = 20.dp)
                            .padding(top = 24.dp)
                    )
                }
                itemsIndexed(
                    items = page.tracks,
                    key = { index, track -> "plsong-$index-${track.id}" }
                ) { index, track ->
                    ArtistSongRow(
                        track = track,
                        isCurrent = currentId == track.id,
                        playing = isPlaying,
                        onClick = { onPlay(page.tracks, index) }
                    )
                }
            }
            item(key = "bottom") {
                Spacer(Modifier.height(detailBottomInset()))
            }
        }
        CollapsingDetailTopBar(
            state = listState,
            title = page.title,
            onBack = onBack,
            heroHeightPx = heroHeightPx,
            modifier = Modifier.align(Alignment.TopCenter)
        )
    }
}


@Composable
private fun AlbumHeader(page: Collection, onOpen: (Target) -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(72.dp))
        val coverShape = RoundedCornerShape(16.dp)
        Box(
            modifier = Modifier
                .size(240.dp)
                .shadow(
                    elevation = 18.dp,
                    shape = coverShape,
                    clip = false,
                    ambientColor = Color.Black.copy(alpha = 0.35f),
                    spotColor = Color.Black.copy(alpha = 0.35f)
                )
                .clip(coverShape)
        ) {
            ThumbImage(
                thumbs = page.thumbs,
                modifier = Modifier.fillMaxSize(),
                minPx = 640,
                cornerRadius = 16.dp
            )
        }
        Spacer(Modifier.height(20.dp))
        Text(
            text = page.title,
            modifier = Modifier.padding(horizontal = 20.dp),
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = 27.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 32.sp,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        val artists = page.artists.filter { it.name.isNotBlank() }
        if (artists.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            ArtistLinkLine(
                artists = artists,
                onOpen = onOpen,
                modifier = Modifier.padding(horizontal = 20.dp)
            )
        }
        val meta = albumMeta(page)
        if (meta.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = meta,
                modifier = Modifier.padding(horizontal = 20.dp),
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.72f),
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        val description = page.description
        if (!description.isNullOrBlank()) {
            Spacer(Modifier.height(12.dp))
            ExpandableBio(
                text = description,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ArtistLinkLine(
    artists: List<Link>,
    onOpen: (Target) -> Unit,
    modifier: Modifier = Modifier
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalArrangement = Arrangement.Center
    ) {
        artists.forEachIndexed { index, artist ->
            if (index > 0) {
                Text(
                    text = ", ",
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.72f),
                    fontSize = 15.sp
                )
            }
            val id = artist.id
            if (!id.isNullOrBlank()) {
                Text(
                    text = artist.name,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClickLabel = "Open artist ${artist.name}") {
                            onOpen(Target.Artist(id))
                        }
                        .padding(horizontal = 2.dp, vertical = 4.dp),
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Text(
                    text = artist.name,
                    modifier = Modifier.padding(horizontal = 2.dp, vertical = 4.dp),
                    color = MaterialTheme.colorScheme.onBackground,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private val YEAR_REGEX = Regex("""\b(?:19|20)\d{2}\b""")

private fun albumMeta(page: Collection): String {
    val year = YEAR_REGEX.find(page.subtitle)?.value
    val songs = if (page.tracks.isNotEmpty()) page.tracks.size else page.count?.toInt() ?: 0
    val totalSeconds = page.tracks.sumOf { it.duration?.toLong() ?: 0L }
    val parts = buildList {
        if (!year.isNullOrBlank()) add(year)
        if (songs > 0) add(if (songs == 1) "1 song" else "$songs songs")
        formatTotalDurationOrNull(totalSeconds)?.let { add(it) }
    }
    return parts.joinToString(" · ")
}

private fun playlistMeta(page: Collection): String {
    val songs = if (page.tracks.isNotEmpty()) page.tracks.size else page.count?.toInt() ?: 0
    val totalSeconds = page.tracks.sumOf { it.duration?.toLong() ?: 0L }
    val parts = buildList {
        if (songs > 0) add(if (songs == 1) "1 song" else "$songs songs")
        formatTotalDurationOrNull(totalSeconds)?.let { add(it) }
    }
    return parts.joinToString(" · ")
}

@Composable
private fun MoreByArtist(
    artist: Link,
    state: MoreByState,
    onOpen: (Target) -> Unit
) {
    val artistId = artist.id.orEmpty()
    val shelves = (state as? MoreByState.Loaded)?.shelves.orEmpty()
    if (shelves.isNotEmpty()) {
        Column(Modifier.fillMaxWidth()) {
            SectionHeading(
                title = "More by ${artist.name}",
                modifier = Modifier
                    .padding(horizontal = 20.dp)
                    .padding(top = 24.dp)
            )
            shelves.forEachIndexed { index, shelf ->
                if (shelves.size > 1) {
                    Text(
                        text = shelf.title,
                        modifier = Modifier
                            .padding(horizontal = 20.dp)
                            .padding(top = 14.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                HorizontalCoverRow(
                    cards = shelf.cards,
                    onOpen = onOpen,
                    modifier = Modifier.padding(top = if (shelves.size > 1) 8.dp else 10.dp)
                )
            }
        }
    } else {
        TextButton(
            onClick = { if (artistId.isNotBlank()) onOpen(Target.Artist(artistId)) },
            modifier = Modifier.padding(horizontal = 10.dp).padding(top = 16.dp)
        ) {
            Text(
                text = "More by ${artist.name}",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}
