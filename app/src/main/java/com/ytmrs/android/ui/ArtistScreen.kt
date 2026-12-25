package com.ytmrs.android.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ytmrs.android.CoreClient
import com.ytmrs.android.playback.PlaybackManager
import com.ytmrs.core.ArtistPage
import com.ytmrs.core.ReleaseShelf
import com.ytmrs.core.Target
import com.ytmrs.core.Track
import kotlinx.coroutines.launch

data class ShelfUi(
    val shelf: ReleaseShelf,
    val loading: Boolean = false,
    val done: Boolean = false,
    val failed: Boolean = false
)

@Composable
fun ArtistScreen(
    id: String,
    onBack: () -> Unit,
    onOpen: (Target) -> Unit,
    onPlay: (List<Track>, Int) -> Unit
) {
    var state by remember(id) { mutableStateOf<LoadState<ArtistPage>>(LoadState.Loading) }
    var shelves by remember(id) { mutableStateOf<List<ShelfUi>>(emptyList()) }
    var retry by remember(id) { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(id, retry) {
        state = LoadState.Loading
        try {
            val page = CoreClient.io { artist(id) }
            shelves = page.releases.map { ShelfUi(it) }
            state = LoadState.Ready(page)
        } catch (e: Exception) {
            state = LoadState.Failed(e.message ?: "Could not load this artist")
        }
    }

    val loadMoreShelf: (Int) -> Unit = { index ->
        val current = shelves.getOrNull(index)
        if (current != null && !current.loading && (!current.done || current.failed)) {
            val browseId = current.shelf.browseId
            val params = current.shelf.params
            if (browseId != null && params != null) {
                shelves = shelves.mapIndexed { i, s ->
                    if (i == index) s.copy(loading = true, failed = false) else s
                }
                scope.launch {
                    try {
                        val more = CoreClient.io {
                            artistReleases(
                                browseId,
                                params,
                                current.shelf.continuation
                            )
                        }
                        shelves = shelves.mapIndexed { i, s ->
                            if (i != index) {
                                s
                            } else {
                                s.copy(
                                    shelf = s.shelf.copy(
                                        cards = s.shelf.cards + more.cards,
                                        continuation = more.continuation
                                    ),
                                    loading = false,
                                    done = more.continuation == null,
                                    failed = false
                                )
                            }
                        }
                    } catch (_: Exception) {
                        shelves = shelves.mapIndexed { i, s ->
                            if (i == index) s.copy(loading = false, done = true, failed = true) else s
                        }
                    }
                }
            }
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
                title = "Artist",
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
                title = "Artist",
                onBack = onBack,
                heroHeightPx = 0,
                modifier = Modifier.align(Alignment.TopCenter)
            )
        }
        is LoadState.Ready -> ArtistContent(
            artist = s.value,
            shelves = shelves,
            onBack = onBack,
            onOpen = onOpen,
            onPlay = onPlay,
            loadMoreShelf = loadMoreShelf
        )
    }
}

@Composable
private fun ArtistContent(
    artist: ArtistPage,
    shelves: List<ShelfUi>,
    onBack: () -> Unit,
    onOpen: (Target) -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    loadMoreShelf: (Int) -> Unit
) {
    val context = LocalContext.current
    val playback = remember { PlaybackManager.get(context) }
    val currentId by remember { derivedStateOf { playback.state.current?.id } }
    val isPlaying by remember {
        derivedStateOf { playback.state.playing && !playback.state.buffering }
    }
    val listState = remember(artist.id) { LazyListState() }
    val density = LocalDensity.current
    val heroHeight: Dp = if (artist.banner.isNotEmpty()) 360.dp else 300.dp
    val heroHeightPx = remember(heroHeight, density) { with(density) { heroHeight.roundToPx() } }
    val heroVisible by remember(listState, density) {
        derivedStateOf {
            listState.firstVisibleItemIndex == 0 &&
                listState.firstVisibleItemScrollOffset < with(density) { 12.dp.toPx() }
        }
    }
    LaunchedEffect(heroVisible) { DetailHeroVisibility.visible = heroVisible }
    DisposableEffect(Unit) { onDispose { DetailHeroVisibility.visible = true } }

    val stats = buildList {
        formatStatOrNull(artist.monthlyAudience)?.let { add("$it monthly audience") }
        formatStatOrNull(artist.subscribers)?.let { add("$it subscribers") }
    }.joinToString(" · ")

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize()
        ) {
            item(key = "hero") {
                DetailHero(title = artist.name, thumbs = artist.banner, height = heroHeight)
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
                    onPlay = { if (artist.top.isNotEmpty()) onPlay(artist.top, 0) },
                    onShuffle = { if (artist.top.isNotEmpty()) onPlay(artist.top.shuffled(), 0) },
                    enabled = artist.top.isNotEmpty(),
                    modifier = Modifier
                        .padding(horizontal = 20.dp)
                        .padding(top = if (stats.isNotBlank()) 24.dp else 20.dp)
                )
            }
            val description = artist.description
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
            if (artist.top.isNotEmpty()) {
                item(key = "top-title") {
                    SectionHeading(
                        title = "Top songs",
                        modifier = Modifier
                            .padding(horizontal = 20.dp)
                            .padding(top = 24.dp)
                    )
                }
                itemsIndexed(
                    items = artist.top,
                    key = { _, track -> "song-${track.id}" }
                ) { index, track ->
                    ArtistSongRow(
                        track = track,
                        isCurrent = currentId == track.id,
                        playing = isPlaying,
                        onClick = { onPlay(artist.top, index) }
                    )
                }
            }
            shelves.forEachIndexed { index, item ->
                item(key = "shelf-$index-title") {
                    SectionHeading(
                        title = item.shelf.title,
                        modifier = Modifier
                            .padding(horizontal = 20.dp)
                            .padding(top = 24.dp),
                        action = {
                            when {
                                item.loading -> CircularProgressIndicator(
                                    modifier = Modifier
                                        .padding(8.dp)
                                        .size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                item.failed -> TextButton(onClick = { loadMoreShelf(index) }) {
                                    Text("Try again")
                                }
                                !item.done && item.shelf.browseId != null &&
                                    item.shelf.params != null -> TextButton(
                                    onClick = { loadMoreShelf(index) }
                                ) {
                                    Text("Show more")
                                }
                            }
                        }
                    )
                }
                item(key = "shelf-$index") {
                    HorizontalCoverRow(
                        cards = item.shelf.cards,
                        onOpen = onOpen,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
            if (artist.videos.isNotEmpty()) {
                item(key = "videos-title") {
                    SectionHeading(
                        title = "Videos",
                        modifier = Modifier
                            .padding(horizontal = 20.dp)
                            .padding(top = 24.dp)
                    )
                }
                item(key = "videos") {
                    Box(Modifier.padding(top = 8.dp)) {
                        CardRow(
                            cards = artist.videos,
                            onOpen = onOpen,
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            glassCards = false
                        )
                    }
                }
            }
            if (artist.playlists.isNotEmpty()) {
                item(key = "playlists-title") {
                    SectionHeading(
                        title = "Playlists",
                        modifier = Modifier
                            .padding(horizontal = 20.dp)
                            .padding(top = 24.dp)
                    )
                }
                item(key = "playlists") {
                    Box(Modifier.padding(top = 8.dp)) {
                        CardRow(
                            cards = artist.playlists,
                            onOpen = onOpen,
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            glassCards = false
                        )
                    }
                }
            }
            if (artist.similar.isNotEmpty()) {
                item(key = "similar-title") {
                    SectionHeading(
                        title = "Similar artists",
                        modifier = Modifier
                            .padding(horizontal = 20.dp)
                            .padding(top = 24.dp)
                    )
                }
                item(key = "similar") {
                    Box(Modifier.padding(top = 8.dp)) {
                        CardRow(
                            cards = artist.similar,
                            onOpen = onOpen,
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            glassCards = false
                        )
                    }
                }
            }
            item(key = "bottom") {
                Spacer(Modifier.height(detailBottomInset()))
            }
        }
        CollapsingDetailTopBar(
            state = listState,
            title = artist.name,
            onBack = onBack,
            heroHeightPx = heroHeightPx,
            modifier = Modifier.align(Alignment.TopCenter)
        )
    }
}

