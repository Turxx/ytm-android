package com.ytmrs.android.ui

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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ytmrs.android.CoreClient
import com.ytmrs.core.Collection
import com.ytmrs.core.Track

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionScreen(
    id: String,
    isAlbum: Boolean,
    onBack: () -> Unit,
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

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                val ready = (state as? LoadState.Ready)?.value
                Text(
                    text = ready?.title ?: if (isAlbum) "Album" else "Playlist",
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
                val page = s.value
                LazyColumn(Modifier.fillMaxSize()) {
                    item { CollectionHeader(page, onPlay) }
                    itemsIndexed(page.tracks) { i, track ->
                        TrackRow(
                            track = track,
                            index = track.trackNr?.toInt() ?: (i + 1),
                            onClick = { onPlay(page.tracks, i) }
                        )
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
}

@Composable
private fun CollectionHeader(page: Collection, onPlay: (List<Track>, Int) -> Unit) {
    val description = page.description
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ThumbImage(
                thumbs = page.thumbs,
                modifier = Modifier.size(132.dp),
                minPx = 320
            )
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = if (page.isAlbum) "Album" else "Playlist",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = page.title,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 26.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
                val subtitle = page.subtitle
                val count = formatCount(page.count)
                val detail = buildList {
                    if (subtitle.isNotBlank()) add(subtitle)
                    if (!page.isAlbum && count != null) add("$count songs")
                }.joinToString(" • ")
                if (detail.isNotBlank()) {
                    Text(
                        text = detail,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        if (!description.isNullOrBlank()) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = description,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = { if (page.tracks.isNotEmpty()) onPlay(page.tracks, 0) },
            enabled = page.tracks.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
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
        Spacer(Modifier.height(10.dp))
    }
}
