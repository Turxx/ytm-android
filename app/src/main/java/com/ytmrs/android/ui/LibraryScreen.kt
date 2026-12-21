package com.ytmrs.android.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.ytmrs.android.CoreClient
import com.ytmrs.android.CookieImport
import com.ytmrs.android.playback.PlaybackManager
import com.ytmrs.core.Card
import com.ytmrs.core.Target
import com.ytmrs.core.Track
import kotlinx.coroutines.launch

@Composable
fun LibraryScreen(
    accountVm: AccountViewModel,
    libraryVm: LibraryViewModel,
    playback: PlaybackManager,
    onSignIn: () -> Unit,
    onOpen: (Target) -> Unit,
    onPlay: (List<Track>, Int) -> Unit
) {
    val context = LocalContext.current
    val account = accountVm.state
    var showCookieDialog by remember { mutableStateOf(false) }
    var source by remember { mutableIntStateOf(0) }
    LaunchedEffect(account.signedIn, accountVm.revision) {
        if (account.signedIn) libraryVm.onAccountChanged(accountVm.revision) else libraryVm.reset()
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Library",
                modifier = Modifier.weight(1f),
                color = MaterialTheme.colorScheme.onBackground,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold
            )
            if (source == 0 && account.signedIn) {
                IconButton(onClick = libraryVm::retry) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Refresh library",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("YouTube Music", "On this phone", "Downloads", "Spotify").forEachIndexed { i, label ->
                FilterChip(
                    selected = source == i,
                    onClick = { source = i },
                    label = { Text(label, fontSize = 12.sp, maxLines = 1) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.onBackground,
                        selectedLabelColor = MaterialTheme.colorScheme.background,
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        labelColor = MaterialTheme.colorScheme.onSurface
                    )
                )
            }
        }
        if (source == 3) {
            SpotifyView(playback = playback, onPlay = onPlay)
        } else if (source == 2) {
            DownloadsView(playback = playback, onPlay = onPlay)
        } else if (source == 1) {
            LocalLibraryView(playback = playback, onPlay = onPlay)
        } else if (!account.signedIn) {
            SignedOutPanel(
                busy = account.busy,
                onSignIn = onSignIn,
                onPasteCookies = { showCookieDialog = true }
            )
            if (showCookieDialog) {
                CookieDialog(
                    onDismiss = { showCookieDialog = false },
                    onSubmit = { header ->
                        showCookieDialog = false
                        accountVm.signIn(header)
                    }
                )
            }
        } else {
            AccountRow(account, onSignOut = accountVm::signOut)
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(LibraryTab.values().toList()) { tab ->
                    FilterChip(
                        selected = libraryVm.tab == tab,
                        onClick = { libraryVm.select(tab) },
                        label = { Text(tab.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.onBackground,
                            selectedLabelColor = MaterialTheme.colorScheme.background,
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            labelColor = MaterialTheme.colorScheme.onSurface
                        )
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            when (val s = libraryVm.state) {
                is LoadState.Loading -> LoadingBox()
                is LoadState.Failed -> ErrorBox(s.message, libraryVm::retry)
                is LoadState.Ready -> LibraryList(
                    content = s.value,
                    tab = libraryVm.tab,
                    playback = playback,
                    accountVm = accountVm,
                    onOpen = onOpen,
                    onPlay = onPlay
                )
            }
        }
    }
}

@Composable
private fun AccountRow(account: AccountUi, onSignOut: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val photo = account.account?.photo
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.AccountCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(40.dp)
            )
            if (!photo.isNullOrBlank()) {
                AsyncImage(
                    model = photo,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = account.account?.name ?: "Signed in",
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "Signed in to YouTube Music",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp
            )
        }
        TextButton(onClick = onSignOut) { Text("Sign out") }
    }
}

@Composable
private fun SignedOutPanel(busy: Boolean, onSignIn: () -> Unit, onPasteCookies: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Default.AccountCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(76.dp)
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = "Sign in to YouTube Music",
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "See your library, likes and listening history on Home. Browsing and playing still work without an account.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = onSignIn,
            enabled = !busy,
            shape = RoundedCornerShape(24.dp)
        ) {
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
                Spacer(Modifier.width(8.dp))
                Text("Signing in…")
            } else {
                Text("Sign in", fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(10.dp))
        TextButton(onClick = onPasteCookies, enabled = !busy) {
            Text("Use cookies from a browser")
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Google blocks sign-in inside apps. If the Sign in page says \"Try using a different browser\", close it and use cookies from a browser instead.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun CookieDialog(onDismiss: () -> Unit, onSubmit: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Use cookies from a browser") },
        text = {
            Column {
                Text(
                    text = "On a computer, sign in to music.youtube.com in a private window. Export cookies.txt with a cookie export extension, or copy the Cookie header of a youtube.com request from Developer Tools (Network). Paste it here.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        error = null
                    },
                    label = { Text("Cookies") },
                    minLines = 3,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth()
                )
                if (error != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = error!!,
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 12.sp
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val header = CookieImport.toHeader(text)
                if (header == null) {
                    error = "No YouTube sign-in cookie found. Paste the full Cookie header or cookies.txt content."
                } else {
                    onSubmit(header)
                }
            }) { Text("Sign in") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun LibraryList(
    content: LibraryContent,
    tab: LibraryTab,
    playback: PlaybackManager,
    accountVm: AccountViewModel,
    onOpen: (Target) -> Unit,
    onPlay: (List<Track>, Int) -> Unit
) {
    when (content) {
        is LibraryContent.Cards -> {
            if (content.items.isEmpty()) {
                LibraryEmpty("Nothing saved yet")
            } else if (tab == LibraryTab.ARTISTS) {
                ArtistCards(content.items, onOpen)
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    item(key = "cards") {
                        Spacer(Modifier.height(8.dp))
                        CardGrid(content.items, onOpen)
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
        }
        is LibraryContent.Tracks -> TrackList(
            tracks = content.items,
            tab = tab,
            playback = playback,
            accountVm = accountVm,
            onOpen = onOpen,
            onPlay = onPlay
        )
    }
}

@Composable
private fun TrackList(
    tracks: List<Track>,
    tab: LibraryTab,
    playback: PlaybackManager,
    accountVm: AccountViewModel,
    onOpen: (Target) -> Unit,
    onPlay: (List<Track>, Int) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    var sortField by remember { mutableStateOf(LibrarySort.loadField(context)) }
    var sortAsc by remember { mutableStateOf(LibrarySort.loadAsc(context)) }
    var sortOpen by remember { mutableStateOf(false) }

    val shown = remember(tracks, query, sortField, sortAsc) {
        val q = query.trim()
        val filtered = if (q.isBlank()) tracks else tracks.filter { t ->
            t.title.contains(q, ignoreCase = true) ||
                t.artists.any { it.name.contains(q, ignoreCase = true) }
        }
        val comparator = when (sortField) {
            LibrarySortField.TITLE -> compareBy<Track> { it.title.lowercase() }
            LibrarySortField.ARTIST -> compareBy<Track> { t ->
                t.artists.joinToString(", ") { it.name }.lowercase()
            }
            LibrarySortField.DURATION -> compareBy<Track> { it.duration?.toLong() ?: 0L }
        }
        val ordered = filtered.sortedWith(comparator)
        if (sortAsc) ordered else ordered.reversed()
    }
    val totalSeconds = remember(tracks) {
        tracks.sumOf { it.duration?.toLong() ?: 0L }
    }

    LazyColumn(Modifier.fillMaxSize()) {
        item(key = "library-header") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = if (tab == LibraryTab.HISTORY) "History" else "Liked songs",
                    color = MaterialTheme.colorScheme.onBackground,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${tracks.size} Tracks · ${formatTotalDuration(totalSeconds)}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button(
                        onClick = { if (shown.isNotEmpty()) onPlay(shown, 0) },
                        enabled = shown.isNotEmpty(),
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp),
                        shape = RoundedCornerShape(24.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.onBackground,
                            contentColor = MaterialTheme.colorScheme.background
                        )
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Play", fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = { if (shown.isNotEmpty()) onPlay(shown.shuffled(), 0) },
                        enabled = shown.isNotEmpty(),
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp),
                        shape = RoundedCornerShape(24.dp)
                    ) {
                        Icon(Icons.Rounded.Shuffle, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Shuffle", fontWeight = FontWeight.SemiBold)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (searchOpen) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            modifier = Modifier.weight(1f),
                            placeholder = { Text("Search songs") },
                            singleLine = true,
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            shape = RoundedCornerShape(24.dp)
                        )
                        IconButton(onClick = {
                            searchOpen = false
                            query = ""
                        }) {
                            Icon(Icons.Default.Close, contentDescription = "Close search")
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { searchOpen = true }) {
                            Icon(Icons.Default.Search, contentDescription = "Search songs")
                        }
                    }
                    Box {
                        IconButton(onClick = { sortOpen = true }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Sort,
                                contentDescription = "Sort songs"
                            )
                        }
                        DropdownMenu(
                            expanded = sortOpen,
                            onDismissRequest = { sortOpen = false }
                        ) {
                            for (field in LibrarySortField.values()) {
                                DropdownMenuItem(
                                    text = { Text(field.label) },
                                    onClick = {
                                        sortField = field
                                        LibrarySort.saveField(context, field)
                                        sortOpen = false
                                    },
                                    leadingIcon = {
                                        if (sortField == field) {
                                            Icon(Icons.Default.Check, contentDescription = null)
                                        }
                                    }
                                )
                            }
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text(if (sortAsc) "Ascending" else "Descending") },
                                onClick = {
                                    sortAsc = !sortAsc
                                    LibrarySort.saveAsc(context, sortAsc)
                                    sortOpen = false
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (sortAsc) Icons.Default.ArrowUpward
                                        else Icons.Default.ArrowDownward,
                                        contentDescription = null
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
        if (shown.isEmpty()) {
            item(key = "library-empty") {
                Text(
                    text = if (query.isBlank()) "No songs yet" else "No songs match \"$query\"",
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(32.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            itemsIndexed(
                items = shown,
                key = { _, track -> track.id },
                contentType = { _, _ -> "song" }
            ) { index, track ->
                SongListRow(
                    track = track,
                    onClick = { onPlay(shown, index) },
                    playback = playback,
                    onOpen = onOpen,
                    onFavorite = {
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
            }
            item(key = "library-bottom") { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun SongListRow(
    track: Track,
    onClick: () -> Unit,
    playback: PlaybackManager,
    onOpen: (Target) -> Unit,
    onFavorite: () -> Unit
) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val artistLink = track.artists.firstOrNull { !it.id.isNullOrBlank() }
    val albumLink = track.album?.id?.takeIf { it.isNotBlank() }
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ThumbImage(track.thumbs, Modifier.size(56.dp), minPx = 120)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val artist = track.artists.joinToString(", ") { it.name }
                if (artist.isNotBlank()) {
                    Text(
                        text = artist,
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
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "More options for ${track.title}"
                    )
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Play next") },
                        onClick = {
                            menu = false
                            playback.addToQueue(track, next = true)
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Add to queue") },
                        onClick = {
                            menu = false
                            playback.addToQueue(track, next = false)
                        }
                    )
                    if (artistLink?.id != null) {
                        DropdownMenuItem(
                            text = { Text("Go to artist") },
                            onClick = {
                                menu = false
                                onOpen(Target.Artist(artistLink.id!!))
                            }
                        )
                    }
                    if (albumLink != null) {
                        DropdownMenuItem(
                            text = { Text("Go to album") },
                            onClick = {
                                menu = false
                                onOpen(Target.Album(albumLink))
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Favorite") },
                        onClick = {
                            menu = false
                            onFavorite()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Share") },
                        onClick = {
                            menu = false
                            shareTrack(context, track)
                        }
                    )
                }
            }
        }
        HorizontalDivider(
            modifier = Modifier.padding(start = 84.dp, end = 16.dp),
            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
        )
    }
}

@Composable
private fun ArtistCards(cards: List<Card>, onOpen: (Target) -> Unit) {
    var asGrid by remember { mutableStateOf(true) }
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${cards.size} artists",
                modifier = Modifier.weight(1f),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp
            )
            IconButton(onClick = { asGrid = !asGrid }) {
                Icon(
                    imageVector = if (asGrid) Icons.Default.ViewList else Icons.Default.GridView,
                    contentDescription = if (asGrid) "Show as list" else "Show as grid"
                )
            }
        }
        if (asGrid) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(
                    items = cards,
                    key = { card -> card.target.toString() },
                    contentType = { "artist" }
                ) { card ->
                    ArtistGridItem(card, onOpen)
                }
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(
                    items = cards,
                    key = { card -> card.target.toString() },
                    contentType = { "artist-row" }
                ) { card ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpen(card.target) }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ArtistAvatar(card = card, modifier = Modifier.size(52.dp), textSize = 20.sp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = card.title,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (card.subtitle.isNotBlank()) {
                                Text(
                                    text = card.subtitle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtistGridItem(card: Card, onOpen: (Target) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpen(card.target) },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        ArtistAvatar(card = card, modifier = Modifier.fillMaxWidth().aspectRatio(1f), textSize = 34.sp)
        Spacer(Modifier.height(6.dp))
        Text(
            text = card.title,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (card.subtitle.isNotBlank()) {
            Text(
                text = card.subtitle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ArtistAvatar(card: Card, modifier: Modifier, textSize: TextUnit) {
    val url = remember(card.thumbs) { thumbUrl(card.thumbs, 240) }
    if (url != null) {
        Box(
            modifier = modifier
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            AsyncImage(
                model = url,
                contentDescription = card.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    } else {
        InitialAvatar(name = card.title, modifier = modifier, textSize = textSize)
    }
}

@Composable
private fun LibraryEmpty(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp,
            textAlign = TextAlign.Center
        )
    }
}

enum class LibrarySortField(val label: String) {
    TITLE("Title"),
    ARTIST("Artist"),
    DURATION("Duration")
}

internal object LibrarySort {
    private const val PREFS = "ytm_library_sort"

    fun loadField(context: Context): LibrarySortField {
        val raw = prefs(context).getString("field", null) ?: return LibrarySortField.TITLE
        return runCatching { LibrarySortField.valueOf(raw) }.getOrDefault(LibrarySortField.TITLE)
    }

    fun saveField(context: Context, field: LibrarySortField) {
        prefs(context).edit().putString("field", field.name).apply()
    }

    fun loadAsc(context: Context): Boolean = prefs(context).getBoolean("asc", true)

    fun saveAsc(context: Context, asc: Boolean) {
        prefs(context).edit().putBoolean("asc", asc).apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

private fun shareTrack(context: Context, track: Track) {
    val link = "https://music.youtube.com/watch?v=${track.id}"
    val artists = track.artists.joinToString(", ") { it.name }
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, track.title)
        putExtra(Intent.EXTRA_TEXT, "${track.title} - $artists\n$link")
    }
    runCatching { context.startActivity(Intent.createChooser(send, "Share song")) }
}
