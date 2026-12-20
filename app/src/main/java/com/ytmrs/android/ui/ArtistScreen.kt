package com.ytmrs.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ytmrs.android.CoreClient
import com.ytmrs.core.ArtistPage
import com.ytmrs.core.ReleaseShelf
import com.ytmrs.core.Target
import com.ytmrs.core.Track
import kotlinx.coroutines.launch

data class ShelfUi(
    val shelf: ReleaseShelf,
    val loading: Boolean = false,
    val done: Boolean = false
)

@OptIn(ExperimentalMaterial3Api::class)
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
        if (current != null && !current.loading && !current.done) {
            val browseId = current.shelf.browseId
            val params = current.shelf.params
            if (browseId != null && params != null) {
                shelves = shelves.mapIndexed { i, s ->
                    if (i == index) s.copy(loading = true) else s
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
                                    done = more.continuation == null
                                )
                            }
                        }
                    } catch (_: Exception) {
                        shelves = shelves.mapIndexed { i, s ->
                            if (i == index) s.copy(loading = false, done = true) else s
                        }
                    }
                }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                val ready = (state as? LoadState.Ready)?.value
                Text(
                    text = ready?.name ?: "Artist",
                    fontSize = 18.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent,
                titleContentColor = MaterialTheme.colorScheme.onBackground,
                navigationIconContentColor = MaterialTheme.colorScheme.onBackground
            ),
            windowInsets = WindowInsets(0, 0, 0, 0)
        )
        when (val s = state) {
            is LoadState.Loading -> LoadingBox()
            is LoadState.Failed -> ErrorBox(s.message) { retry++ }
            is LoadState.Ready -> {
                val artist = s.value
                LazyColumn(Modifier.fillMaxSize()) {
                    item { ArtistHeader(artist, onPlay) }
                    if (artist.top.isNotEmpty()) {
                        item { SectionTitle("Top songs") }
                        itemsIndexed(artist.top) { i, track ->
                            TrackRow(track, index = i + 1, onClick = { onPlay(artist.top, i) })
                        }
                    }
                    itemsIndexed(shelves) { index, item ->
                        Column(Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 8.dp, top = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = item.shelf.title,
                                    modifier = Modifier.weight(1f),
                                    color = MaterialTheme.colorScheme.onBackground,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                if (item.loading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier
                                            .padding(12.dp)
                                            .size(20.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                } else if (!item.done && item.shelf.browseId != null && item.shelf.params != null) {
                                    TextButton(onClick = { loadMoreShelf(index) }) {
                                        Text("Show more")
                                    }
                                }
                            }
                            CardRow(item.shelf.cards, onOpen)
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                    if (artist.videos.isNotEmpty()) {
                        item { SectionTitle("Videos") }
                        item { CardRow(artist.videos, onOpen) }
                    }
                    if (artist.playlists.isNotEmpty()) {
                        item { SectionTitle("Playlists") }
                        item { CardRow(artist.playlists, onOpen) }
                    }
                    if (artist.similar.isNotEmpty()) {
                        item { SectionTitle("Similar artists") }
                        item { CardRow(artist.similar, onOpen) }
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
}

@Composable
private fun ArtistHeader(artist: ArtistPage, onPlay: (List<Track>, Int) -> Unit) {
    val description = artist.description
    Column(Modifier.fillMaxWidth()) {
        if (artist.banner.isNotEmpty()) {
            ThumbImage(
                thumbs = artist.banner,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(170.dp),
                minPx = 720
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                InitialAvatar(
                    name = artist.name,
                    modifier = Modifier.size(110.dp),
                    textSize = 44.sp
                )
            }
        }
        Column(Modifier.padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(14.dp))
            Text(
                text = artist.name,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 32.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            val subscribers = formatExact(artist.subscribers)
            val monthly = formatCount(artist.monthlyAudience)
            val songCount = artist.top.size
            val totalSeconds = artist.top.sumOf { it.duration?.toLong() ?: 0L }
            val stats = buildList {
                if (songCount > 0) add("$songCount songs · ${formatTotalDuration(totalSeconds)}")
                if (monthly != null) add("$monthly monthly audience")
                if (subscribers != null) add("$subscribers subscribers")
            }.joinToString(" • ")
            Text(
                text = stats,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp
            )
            if (!description.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = description,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { if (artist.top.isNotEmpty()) onPlay(artist.top, 0) },
                    enabled = artist.top.isNotEmpty(),
                    shape = RoundedCornerShape(24.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Play", fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = { if (artist.top.isNotEmpty()) onPlay(artist.top.shuffled(), 0) },
                    enabled = artist.top.isNotEmpty(),
                    shape = RoundedCornerShape(24.dp)
                ) {
                    Icon(Icons.Rounded.Shuffle, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Shuffle", fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}
