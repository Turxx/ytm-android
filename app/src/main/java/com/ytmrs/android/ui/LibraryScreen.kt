package com.ytmrs.android.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.TabRow
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.ytmrs.android.CoreClient
import com.ytmrs.android.CookieImport
import com.ytmrs.android.downloads.DownloadManager
import com.ytmrs.android.downloads.DownloadedTrack
import com.ytmrs.android.local.LocalLibrary
import com.ytmrs.android.playback.PlaybackManager
import com.ytmrs.android.transfer.ImportedPlaylists
import com.ytmrs.core.Card
import com.ytmrs.core.Link
import com.ytmrs.core.Target
import com.ytmrs.core.Track
import kotlinx.coroutines.launch

enum class LibTab(val label: String) {
    SONGS("Songs"), PLAYLISTS("Playlists"), ALBUMS("Albums"), ARTISTS("Artists")
}

enum class LibSource(val label: String) {
    ALL("All"), YOUTUBE("YouTube Music"), LOCAL("On this phone"), DOWNLOADED("Downloaded")
}

internal object LibraryUiPrefs {
    private const val PREFS = "ytm_library_ui"

    fun loadTab(context: Context): Int =
        prefs(context).getInt("tab", 0).coerceIn(0, LibTab.values().size - 1)

    fun saveTab(context: Context, value: Int) =
        prefs(context).edit().putInt("tab", value).apply()

    fun loadSource(context: Context): Int =
        prefs(context).getInt("source", 1).coerceIn(0, LibSource.values().size - 1)

    fun saveSource(context: Context, value: Int) =
        prefs(context).edit().putInt("source", value).apply()

    fun loadSortField(context: Context): LibrarySortField {
        val raw = prefs(context).getString("sortField", null) ?: return LibrarySortField.TITLE
        return runCatching { LibrarySortField.valueOf(raw) }.getOrDefault(LibrarySortField.TITLE)
    }

    fun saveSortField(context: Context, value: LibrarySortField) =
        prefs(context).edit().putString("sortField", value.name).apply()

    fun loadSortAsc(context: Context): Boolean =
        prefs(context).getBoolean("sortAsc", true)

    fun saveSortAsc(context: Context, value: Boolean) =
        prefs(context).edit().putBoolean("sortAsc", value).apply()

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
@androidx.compose.material3.ExperimentalMaterial3Api
fun LibraryScreen(
    accountVm: AccountViewModel,
    libraryVm: LibraryViewModel,
    playback: PlaybackManager,
    onSignIn: () -> Unit,
    onOpen: (Target) -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    onOpenImport: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val account = accountVm.state
    val downloadedForActions by DownloadManager.items.collectAsState()
    val localTracksForActions = LocalLibrary.tracks

    var tab by remember { mutableIntStateOf(LibraryUiPrefs.loadTab(context)) }
    var source by remember { mutableIntStateOf(LibraryUiPrefs.loadSource(context)) }
    var sortField by remember { mutableStateOf(LibraryUiPrefs.loadSortField(context)) }
    var sortAsc by remember { mutableStateOf(LibraryUiPrefs.loadSortAsc(context)) }
    var query by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }

    var showPlusSheet by remember { mutableStateOf(false) }
    var showAccountSheet by remember { mutableStateOf(false) }
    var showCookieDialog by remember { mutableStateOf(false) }
    var showNewPlaylistDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var showHistoryDialog by remember { mutableStateOf(false) }
    var signOutConfirm by remember { mutableStateOf(false) }
    var accountSheetState = rememberModalBottomSheetState()
    var plusSheetState = rememberModalBottomSheetState()

    val selected = remember { mutableStateOf<MutableSet<String>>(mutableSetOf()) }
    val selectionMode = selected.value.isNotEmpty()

    val listStates = remember { List(LibTab.values().size) { androidx.compose.foundation.lazy.LazyListState() } }

    LaunchedEffect(tab) { LibraryUiPrefs.saveTab(context, tab) }
    LaunchedEffect(source) { LibraryUiPrefs.saveSource(context, source) }
    LaunchedEffect(sortField) { LibraryUiPrefs.saveSortField(context, sortField) }
    LaunchedEffect(sortAsc) { LibraryUiPrefs.saveSortAsc(context, sortAsc) }

    LaunchedEffect(account.signedIn, accountVm.revision) {
        if (account.signedIn) libraryVm.onAccountChanged(accountVm.revision)
        else libraryVm.reset()
    }

    LaunchedEffect(tab, source) {
        if (LibSource.values()[source] == LibSource.YOUTUBE) {
            libraryVm.select(mapLibTab(tab))
        }
    }

    val pagerState = rememberPagerState(initialPage = tab) { LibTab.values().size }
    LaunchedEffect(tab) {
        if (pagerState.currentPage != tab) scope.launch { pagerState.animateScrollToPage(tab) }
    }
    LaunchedEffect(pagerState.currentPage) {
        if (tab != pagerState.currentPage) tab = pagerState.currentPage
    }

    val currentListState = listStates.getOrElse(tab) { rememberLazyListState() }
    val collapsed by remember {
        derivedStateOf {
            currentListState.firstVisibleItemIndex > 0 ||
                currentListState.firstVisibleItemScrollOffset > 12
        }
    }

    var libraryRefreshing by remember { mutableStateOf(false) }
    val libraryRefreshState = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = libraryRefreshing || libraryVm.refreshing,
        state = libraryRefreshState,
        onRefresh = {
            libraryRefreshing = true
            scope.launch {
                runCatching { LocalLibrary.refresh(context) }
                if (LibSource.values()[source] == LibSource.YOUTUBE || LibSource.values()[source] == LibSource.ALL) {
                    libraryVm.retry()
                }
                libraryRefreshing = false
            }
        }
    ) {
    Column(Modifier.fillMaxSize()) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (searchOpen) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Search") },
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
                Text(
                    text = "Library",
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.onBackground,
                    fontSize = if (collapsed) 20.sp else 26.sp,
                    fontWeight = FontWeight.Bold
                )
                IconButton(onClick = { searchOpen = true }) {
                    Icon(Icons.Default.Search, contentDescription = "Search")
                }
                IconButton(onClick = { showPlusSheet = true }) {
                    Icon(Icons.Default.Add, contentDescription = "Add")
                }
                IconButton(onClick = { showAccountSheet = true }) {
                    if (!account.account?.photo.isNullOrBlank()) {
                        AsyncImage(
                            model = account.account?.photo,
                            contentDescription = "Account",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                        )
                    } else {
                        Icon(Icons.Default.AccountCircle, contentDescription = "Account")
                    }
                }
            }
        }

        TabRow(
            selectedTabIndex = tab,
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onBackground
        ) {
            LibTab.values().forEachIndexed { i, t ->
                androidx.compose.material3.Tab(
                    selected = tab == i,
                    onClick = { tab = i },
                    text = { Text(t.label, maxLines = 1) }
                )
            }
        }

        // Slim row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SourceDropdown(
                selected = LibSource.values()[source],
                onSelect = { source = it.ordinal }
            )
            SortDropdown(
                field = sortField,
                asc = sortAsc,
                onSelectField = { sortField = it },
                onToggleAsc = { sortAsc = !sortAsc }
            )
            val actionTracks = currentSongsForSelection(context, source, tab, libraryVm, query, sortField, sortAsc)
            IconButton(
                onClick = {
                    val tracks = currentSongsForSelection(context, source, tab, libraryVm, query, sortField, sortAsc)
                    if (tracks.isNotEmpty()) onPlay(tracks.shuffled(), 0)
                },
                enabled = actionTracks.isNotEmpty()
            ) {
                Icon(Icons.Rounded.Shuffle, contentDescription = "Shuffle library")
            }
            IconButton(
                onClick = {
                    val tracks = currentSongsForSelection(context, source, tab, libraryVm, query, sortField, sortAsc)
                    if (tracks.isNotEmpty()) onPlay(tracks, 0)
                },
                enabled = actionTracks.isNotEmpty()
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = "Play library")
            }
            Spacer(Modifier.weight(1f))
        }

        if (selectionMode) {
            SelectionBar(
                count = selected.value.size,
                onPlayNext = {
                    val tracks = currentSongsForSelection(context, source, tab, libraryVm, query, sortField, sortAsc)
                        .filter { it.id in selected.value }
                    tracks.forEach { playback.addToQueue(it, next = true) }
                    selected.value = mutableSetOf()
                },
                onAddToPlaylist = { showNewPlaylistDialog = true },
                onDownload = {
                    val tracks = currentSongsForSelection(context, source, tab, libraryVm, query, sortField, sortAsc)
                        .filter { it.id in selected.value }
                    tracks.forEach { DownloadManager.download(context, it) }
                    selected.value = mutableSetOf()
                },
                onDelete = {
                    val tracks = currentSongsForSelection(context, source, tab, libraryVm, query, sortField, sortAsc)
                        .filter { it.id in selected.value }
                    scope.launch {
                        var removedRemote = false
                        tracks.forEach { t ->
                            if (LocalLibrary.isLocal(t.id)) {
                                LocalLibrary.tracks.firstOrNull { LocalLibrary.toTrack(it).id == t.id }
                                    ?.let { LocalLibrary.remove(context, it) }
                            } else if (t.id.startsWith(DownloadedTrack.PREFIX)) {
                                DownloadManager.remove(context, t.id.removePrefix(DownloadedTrack.PREFIX))
                            } else {
                                runCatching { CoreClient.io { like(t.id, false) } }
                                    .onSuccess { removedRemote = true }
                            }
                        }
                        runCatching { LocalLibrary.refresh(context) }
                        if (removedRemote && (LibSource.values()[source] == LibSource.YOUTUBE || LibSource.values()[source] == LibSource.ALL)) {
                            libraryVm.retry()
                        }
                        selected.value = mutableSetOf()
                    }
                },
                onClear = { selected.value = mutableSetOf() }
            )
        }

        Box(modifier = Modifier.weight(1f)) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                LibraryPage(
                    page = page,
                    source = LibSource.values()[source],
                    account = account,
                    accountVm = accountVm,
                    libraryVm = libraryVm,
                    playback = playback,
                    context = context,
                    query = query,
                    sortField = sortField,
                    sortAsc = sortAsc,
                    onOpen = onOpen,
                    onPlay = onPlay,
                    onSignIn = onSignIn,
                    onPasteCookies = { showCookieDialog = true },
                    selected = selected,
                    listState = listStates[page]
                )
            }
        }
    }
    }

    if (showPlusSheet) {
        ModalBottomSheet(
            onDismissRequest = { showPlusSheet = false },
            sheetState = plusSheetState
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Add", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                SheetAction("Import playlist") {
                    showPlusSheet = false
                    onOpenImport()
                }
                SheetAction("Add folder") {
                    showPlusSheet = false
                    // folder picking handled in LocalLibraryView; trigger scan prompt
                }
                SheetAction("Scan phone music") {
                    showPlusSheet = false
                    LocalLibrary.startScan(context)
                }
                SheetAction("New playlist") {
                    showPlusSheet = false
                    showNewPlaylistDialog = true
                }
            }
        }
    }

    if (showAccountSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAccountSheet = false },
            sheetState = accountSheetState
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(account.account?.name ?: "Account", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                SheetAction("Sync now") {
                    showAccountSheet = false
                    libraryVm.retry()
                }
                SheetAction("History") {
                    showAccountSheet = false
                    showHistoryDialog = true
                }
                SheetAction("Sign out") {
                    showAccountSheet = false
                    signOutConfirm = true
                }
            }
        }
    }

    if (showCookieDialog) {
        CookieDialog(
            onDismiss = { showCookieDialog = false },
            onSubmit = { header ->
                showCookieDialog = false
                accountVm.signIn(header)
            }
        )
    }

    if (showNewPlaylistDialog) {
        AlertDialog(
            onDismissRequest = { showNewPlaylistDialog = false },
            title = { Text("New playlist") },
            text = {
                OutlinedTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    label = { Text("Playlist name") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val name = newPlaylistName.trim().ifBlank { "New playlist" }
                    val selectedTracks = currentSongsForSelection(context, source, tab, libraryVm, query, sortField, sortAsc)
                        .filter { it.id in selected.value }
                    ImportedPlaylists.add(context, name, selectedTracks.ifEmpty { emptyList() })
                    selected.value = mutableSetOf()
                    newPlaylistName = ""
                    showNewPlaylistDialog = false
                }) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNewPlaylistDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (signOutConfirm) {
        AlertDialog(
            onDismissRequest = { signOutConfirm = false },
            title = { Text("Sign out?") },
            text = { Text("You will be signed out of YouTube Music.") },
            confirmButton = {
                TextButton(onClick = {
                    signOutConfirm = false
                    accountVm.signOut()
                }) { Text("Sign out") }
            },
            dismissButton = {
                TextButton(onClick = { signOutConfirm = false }) { Text("Cancel") }
            }
        )
    }

    if (showHistoryDialog) {
        HistoryDialog(libraryVm = libraryVm, onPlay = onPlay, onDismiss = { showHistoryDialog = false })
    }
}

@Composable
private fun SheetAction(label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Text(label, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun SourceDropdown(selected: LibSource, onSelect: (LibSource) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
            Text(selected.label, fontSize = 12.sp)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            LibSource.values().forEach { s ->
                DropdownMenuItem(
                    text = { Text(s.label) },
                    onClick = {
                        onSelect(s)
                        open = false
                    }
                )
            }
        }
    }
}

@Composable
private fun SortDropdown(
    field: LibrarySortField,
    asc: Boolean,
    onSelectField: (LibrarySortField) -> Unit,
    onToggleAsc: () -> Unit
) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
            Text(field.label, fontSize = 12.sp)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (f in LibrarySortField.values()) {
                DropdownMenuItem(
                    text = { Text(f.label) },
                    onClick = {
                        onSelectField(f)
                        open = false
                    },
                    leadingIcon = {
                        if (field == f) Icon(Icons.Default.Check, contentDescription = null)
                    }
                )
            }
            DropdownMenuItem(
                text = { Text(if (asc) "Ascending" else "Descending") },
                onClick = {
                    onToggleAsc()
                    open = false
                },
                leadingIcon = {
                    Icon(
                        imageVector = if (asc) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
                        contentDescription = null
                    )
                }
            )
        }
    }
}

@Composable
private fun SelectionBar(
    count: Int,
    onPlayNext: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
    onClear: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("$count selected", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = onPlayNext) { Text("Play next", fontSize = 12.sp) }
        TextButton(onClick = onAddToPlaylist) { Text("Playlist", fontSize = 12.sp) }
        TextButton(onClick = onDownload) { Text("Download", fontSize = 12.sp) }
        TextButton(onClick = onDelete) { Text("Delete", fontSize = 12.sp) }
        Spacer(Modifier.weight(1f))
        IconButton(onClick = onClear) { Icon(Icons.Default.Close, contentDescription = "Clear selection") }
    }
}

@Composable
private fun LibraryPage(
    page: Int,
    source: LibSource,
    account: AccountUi,
    accountVm: AccountViewModel,
    libraryVm: LibraryViewModel,
    playback: PlaybackManager,
    context: Context,
    query: String,
    sortField: LibrarySortField,
    sortAsc: Boolean,
    onOpen: (Target) -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    onSignIn: () -> Unit,
    onPasteCookies: () -> Unit,
    selected: androidx.compose.runtime.MutableState<MutableSet<String>>,
    listState: androidx.compose.foundation.lazy.LazyListState
) {
    when (source) {
        LibSource.YOUTUBE -> {
            if (!account.signedIn) {
                SignedOutPanel(
                    busy = account.busy,
                    onSignIn = onSignIn,
                    onPasteCookies = onPasteCookies
                )
                return
            }
            when (val s = libraryVm.state) {
                is LoadState.Loading -> LoadingBox()
                is LoadState.Failed -> ErrorBox(s.message, libraryVm::retry)
                is LoadState.Ready -> {
                    when (s.value) {
                        is LibraryContent.Tracks -> {
                            val tracks = (s.value as LibraryContent.Tracks).items
                            val shown = sortTracks(filterTracks(tracks, query), sortField, sortAsc)
                            SongList(
                                tracks = shown,
                                listState = listState,
                                playback = playback,
                                query = query,
                                selected = selected,
                                onPlay = { idx -> onPlay(shown, idx) },
                                onOpen = onOpen,
                                context = context,
                                accountVm = accountVm,
                                showDownloadedTick = true
                            )
                        }
                        is LibraryContent.Cards -> {
                            val cards = (s.value as LibraryContent.Cards).items
                            val shownCards = if (query.isBlank()) cards else cards.filter {
                                it.title.contains(query, true) || it.subtitle.contains(query, true)
                            }
                            if (page == LibTab.ARTISTS.ordinal) {
                                ArtistList(cards = shownCards, onOpen = onOpen)
                            } else {
                                ItemGrid(cards = shownCards, onOpen = onOpen)
                            }
                        }
                    }
                }
            }
        }
        LibSource.LOCAL -> {
            val all = LocalLibrary.tracks
            if (all.isEmpty() && !LocalLibrary.scanning) {
                EmptyState("No music on this phone yet.", "Scan phone music") {
                    LocalLibrary.startScan(context)
                }
                return
            }
            when (LibTab.values()[page]) {
                LibTab.SONGS -> {
                    val tracks = all
                        .filter { !(it.durationMs < 30000) } // hide <30s by default
                        .let { items ->
                            val q = query.trim()
                            if (q.isBlank()) items else items.filter {
                                it.title.contains(q, true) || it.artist.contains(q, true) || it.album.contains(q, true)
                            }
                        }
                        .map { LocalLibrary.toTrack(it) }
                        .let { sortTracks(it, sortField, sortAsc) }
                    SongList(
                        tracks = tracks,
                        listState = listState,
                        playback = playback,
                        query = query,
                        selected = selected,
                        onPlay = { idx -> onPlay(tracks, idx) },
                        onOpen = onOpen,
                        context = context,
                        accountVm = accountVm,
                        showDownloadedTick = false
                    )
                }
                LibTab.PLAYLISTS -> {
                    val groups = all.groupBy { it.folder.ifBlank { "Music" } }
                        .toList().sortedBy { it.first.lowercase() }
                    FolderList(groups.map { it.first to it.second.map { t -> LocalLibrary.toTrack(t) } }, onPlay)
                }
                LibTab.ALBUMS -> {
                    val groups = all.groupBy { it.album + "\u0000" + it.artist }
                        .toList().sortedBy { it.second.first().album.lowercase() }
                    AlbumGridFromTracks(groups.map { g ->
                        val first = g.second.first()
                        first.album to g.second.map { LocalLibrary.toTrack(it) }
                    }, onPlay)
                }
                LibTab.ARTISTS -> {
                    val groups = all.groupBy { it.artist.ifBlank { "Unknown artist" } }
                        .toList().sortedBy { it.first.lowercase() }
                    ArtistListFromGroups(groups.map { it.first to it.second.map { t -> LocalLibrary.toTrack(t) } }, onPlay)
                }
            }
        }
        LibSource.DOWNLOADED -> {
            val entries by DownloadManager.items.collectAsState()
            val allTracks = entries.map { it.track }
            if (allTracks.isEmpty()) {
                EmptyState("No downloads yet.", "Open a song and download it") {}
                return
            }
            when (LibTab.values()[page]) {
                LibTab.SONGS -> {
                    val q = query.trim().lowercase()
                    val tracks = (if (q.isBlank()) allTracks else allTracks.filter {
                        it.title.lowercase().contains(q) || it.artists.any { a -> a.name.lowercase().contains(q) }
                    }).let { sortTracks(it, sortField, sortAsc) }
                    SongList(
                        tracks = tracks,
                        listState = listState,
                        playback = playback,
                        query = query,
                        selected = selected,
                        onPlay = { idx -> onPlay(tracks, idx) },
                        onOpen = onOpen,
                        context = context,
                        accountVm = accountVm,
                        showDownloadedTick = true
                    )
                }
                LibTab.PLAYLISTS -> {
                    val playlists = mutableListOf<Pair<String, List<Track>>>()
                    if (allTracks.isNotEmpty()) playlists.add("All downloads" to allTracks)
                    for (p in ImportedPlaylists.load(context)) {
                        val ids = p.tracks.map { it.id.removePrefix("dl:") }.toSet()
                        val dl = allTracks.filter { it.id.removePrefix("dl:") in ids }
                        if (dl.isNotEmpty()) playlists.add(p.name to dl)
                    }
                    FolderList(playlists, onPlay)
                }
                LibTab.ALBUMS -> {
                    val groups = allTracks.groupBy { it.album?.name?.takeIf { n -> n.isNotBlank() } ?: "Unknown album" }
                        .toList().sortedBy { it.first.lowercase() }
                    AlbumGridFromTracks(groups.map { it.first to it.second }, onPlay)
                }
                LibTab.ARTISTS -> {
                    val groups = allTracks.groupBy { it.artists.firstOrNull()?.name?.takeIf { n -> n.isNotBlank() } ?: "Unknown artist" }
                        .toList().sortedBy { it.first.lowercase() }
                    ArtistListFromGroups(groups.map { it.first to it.second }, onPlay)
                }
            }
        }
        LibSource.ALL -> {
            // Songs: merge duplicates. Other tabs: combine YTM + local + downloaded.
            when (LibTab.values()[page]) {
                LibTab.SONGS -> {
                    val ytm = (libraryVm.state as? LoadState.Ready)?.value
                        ?.let { (it as? LibraryContent.Tracks)?.items } ?: emptyList()
                    val local = LocalLibrary.tracks.map { LocalLibrary.toTrack(it) }
                    val downloadedItems by DownloadManager.items.collectAsState()
                    val dl = downloadedItems.map { it.track }
                    val merged = mergeSongs(dl, local, ytm)
                    val q = query.trim()
                    val filtered = if (q.isBlank()) merged else merged.filter {
                        it.title.contains(q, true) || it.artists.any { a -> a.name.contains(q, true) }
                    }
                    val shown = sortTracks(filtered, sortField, sortAsc)
                    SongList(
                        tracks = shown,
                        listState = listState,
                        playback = playback,
                        query = query,
                        selected = selected,
                        onPlay = { idx -> onPlay(shown, idx) },
                        onOpen = onOpen,
                        context = context,
                        accountVm = accountVm,
                        showDownloadedTick = true
                    )
                }
                else -> {
                    // Show imported playlists + local folders as simple list.
                    val playlists = mutableListOf<Pair<String, List<Track>>>()
                    for (p in ImportedPlaylists.load(context)) playlists.add(p.name to p.tracks)
                    for (g in LocalLibrary.tracks.groupBy { it.folder.ifBlank { "Music" } }) {
                        playlists.add(g.key to g.value.map { LocalLibrary.toTrack(it) })
                    }
                    if (playlists.isEmpty()) {
                        EmptyState("Nothing here yet.", "Import or scan") {}
                    } else {
                        FolderList(playlists, onPlay)
                    }
                }
            }
        }
    }
}

private fun mapLibTab(i: Int): LibraryTab = when (i) {
    0 -> LibraryTab.SONGS
    1 -> LibraryTab.PLAYLISTS
    2 -> LibraryTab.ALBUMS
    else -> LibraryTab.ARTISTS
}

private fun filterTracks(tracks: List<Track>, query: String): List<Track> {
    val q = query.trim()
    if (q.isBlank()) return tracks
    return tracks.filter {
        it.title.contains(q, true) || it.artists.any { a -> a.name.contains(q, true) }
    }
}

private fun sortTracks(tracks: List<Track>, field: LibrarySortField, asc: Boolean): List<Track> {
    val comparator = when (field) {
        LibrarySortField.TITLE -> compareBy<Track> { it.title.lowercase() }
        LibrarySortField.ARTIST -> compareBy<Track> { t -> t.artists.joinToString(", ") { it.name }.lowercase() }
        LibrarySortField.DURATION -> compareBy<Track> { it.duration?.toLong() ?: 0L }
    }
    val ordered = tracks.sortedWith(comparator)
    return if (asc) ordered else ordered.reversed()
}

private fun mergeSongs(downloaded: List<Track>, local: List<Track>, streaming: List<Track>): List<Track> {
    val result = mutableListOf<Track>()
    fun same(a: Track, b: Track): Boolean {
        if (!a.title.equals(b.title, true)) return false
        val aArtist = a.artists.joinToString { it.name }
        val bArtist = b.artists.joinToString { it.name }
        if (!aArtist.equals(bArtist, true)) return false
        val da = a.duration?.toLong() ?: 0L
        val db = b.duration?.toLong() ?: 0L
        return kotlin.math.abs(da - db) <= 3
    }
    for (t in downloaded + local + streaming) {
        if (result.none { same(it, t) }) result.add(t)
    }
    return result
}

private fun currentSongsForSelection(
    context: Context,
    source: Int,
    tab: Int,
    libraryVm: LibraryViewModel,
    query: String,
    sortField: LibrarySortField,
    sortAsc: Boolean
): List<Track> {
    if (tab != LibTab.SONGS.ordinal) {
        val q = query.trim()
        val localRaw = LocalLibrary.tracks.filter { it.durationMs >= 30000 }
        val localFiltered = if (q.isBlank()) localRaw else localRaw.filter {
            it.title.contains(q, true) || it.artist.contains(q, true) || it.album.contains(q, true)
        }
        val downloads = DownloadManager.items.value.map { it.track }
        val downloadsFiltered = if (q.isBlank()) downloads else downloads.filter {
            it.title.contains(q, true) || it.artists.any { a -> a.name.contains(q, true) }
        }
        return when (LibSource.values()[source]) {
            LibSource.YOUTUBE -> emptyList()
            LibSource.LOCAL -> when (LibTab.values()[tab]) {
                LibTab.PLAYLISTS -> localFiltered
                    .groupBy { it.folder.ifBlank { "Music" } }
                    .toList().sortedBy { it.first.lowercase() }
                    .flatMap { g -> g.second.map { LocalLibrary.toTrack(it) } }
                LibTab.ALBUMS -> localFiltered
                    .groupBy { it.album + "\u0000" + it.artist }
                    .toList().sortedBy { it.second.first().album.lowercase() }
                    .flatMap { g -> g.second.map { LocalLibrary.toTrack(it) } }
                LibTab.ARTISTS -> localFiltered
                    .groupBy { it.artist.ifBlank { "Unknown artist" } }
                    .toList().sortedBy { it.first.lowercase() }
                    .flatMap { g -> g.second.map { LocalLibrary.toTrack(it) } }
                LibTab.SONGS -> emptyList()
            }
            LibSource.DOWNLOADED -> when (LibTab.values()[tab]) {
                LibTab.PLAYLISTS -> downloadsFiltered
                LibTab.ALBUMS -> downloadsFiltered
                    .groupBy { it.album?.name?.takeIf { n -> n.isNotBlank() } ?: "Unknown album" }
                    .toList().sortedBy { it.first.lowercase() }
                    .flatMap { it.second }
                LibTab.ARTISTS -> downloadsFiltered
                    .groupBy { it.artists.firstOrNull()?.name?.takeIf { n -> n.isNotBlank() } ?: "Unknown artist" }
                    .toList().sortedBy { it.first.lowercase() }
                    .flatMap { it.second }
                LibTab.SONGS -> emptyList()
            }
            LibSource.ALL -> {
                val result = mutableListOf<Track>()
                for (p in ImportedPlaylists.load(context)) {
                    val tracks = if (q.isBlank()) p.tracks else p.tracks.filter {
                        it.title.contains(q, true) || it.artists.any { a -> a.name.contains(q, true) }
                    }
                    result.addAll(tracks)
                }
                val folders = localFiltered.groupBy { it.folder.ifBlank { "Music" } }
                    .toList().sortedBy { it.first.lowercase() }
                for (g in folders) result.addAll(g.second.map { LocalLibrary.toTrack(it) })
                result
            }
        }
    }
    return when (LibSource.values()[source]) {
        LibSource.YOUTUBE -> {
            val tracks = (libraryVm.state as? LoadState.Ready)?.value
                ?.let { (it as? LibraryContent.Tracks)?.items } ?: emptyList()
            sortTracks(filterTracks(tracks, query), sortField, sortAsc)
        }
        LibSource.LOCAL -> {
            val tracks = LocalLibrary.tracks
                .filter { it.durationMs >= 30000 }
                .let { items ->
                    val q = query.trim()
                    if (q.isBlank()) items else items.filter {
                        it.title.contains(q, true) || it.artist.contains(q, true) || it.album.contains(q, true)
                    }
                }
                .map { LocalLibrary.toTrack(it) }
            sortTracks(tracks, sortField, sortAsc)
        }
        LibSource.DOWNLOADED -> {
            val tracks = DownloadManager.items.value.map { it.track }
            val q = query.trim().lowercase()
            val filtered = if (q.isBlank()) tracks else tracks.filter {
                it.title.lowercase().contains(q) || it.artists.any { a -> a.name.lowercase().contains(q) }
            }
            sortTracks(filtered, sortField, sortAsc)
        }
        LibSource.ALL -> {
            val ytm = (libraryVm.state as? LoadState.Ready)?.value
                ?.let { (it as? LibraryContent.Tracks)?.items } ?: emptyList()
            val local = LocalLibrary.tracks.filter { it.durationMs >= 30000 }.map { LocalLibrary.toTrack(it) }
            val dl = DownloadManager.items.value.map { it.track }
            val merged = mergeSongs(dl, local, ytm)
            val q = query.trim()
            val filtered = if (q.isBlank()) merged else merged.filter {
                it.title.contains(q, true) || it.artists.any { a -> a.name.contains(q, true) }
            }
            sortTracks(filtered, sortField, sortAsc)
        }
    }
}

@Composable
private fun SongList(
    tracks: List<Track>,
    listState: androidx.compose.foundation.lazy.LazyListState,
    playback: PlaybackManager,
    query: String,
    selected: androidx.compose.runtime.MutableState<MutableSet<String>>,
    onPlay: (Int) -> Unit,
    onOpen: (Target) -> Unit,
    context: Context,
    accountVm: AccountViewModel,
    showDownloadedTick: Boolean
) {
    val scope = rememberCoroutineScope()
    val currentId = playback.state.current?.id

    if (tracks.isEmpty()) {
        EmptyState(
            text = if (query.isBlank()) "No songs yet." else "No songs match \"$query\".",
            action = ""
        ) {}
        return
    }

    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
        itemsIndexed(tracks, key = { _, t -> t.id }, contentType = { _, _ -> "song" }) { index, track ->
            val isSelected = track.id in selected.value
            val isPlaying = track.id == currentId
            SongRow(
                track = track,
                isPlaying = isPlaying,
                isSelected = isSelected,
                selectionMode = selected.value.isNotEmpty(),
                showDownloadedTick = showDownloadedTick && DownloadManager.isDownloaded(context, track.id),
                onClick = {
                    if (selected.value.isNotEmpty()) {
                        val s = selected.value.toMutableSet()
                        if (isSelected) s.remove(track.id) else s.add(track.id)
                        selected.value = s
                    } else {
                        onPlay(index)
                    }
                },
                onLongPress = {
                    val s = selected.value.toMutableSet()
                    s.add(track.id)
                    selected.value = s
                },
                onOpen = onOpen,
                playback = playback,
                accountVm = accountVm,
                context = context
            )
        }
        item(key = "bottom") { Spacer(Modifier.height(80.dp)) }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun SongRow(
    track: Track,
    isPlaying: Boolean,
    isSelected: Boolean,
    selectionMode: Boolean,
    showDownloadedTick: Boolean,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    onOpen: (Target) -> Unit,
    playback: PlaybackManager,
    accountVm: AccountViewModel,
    context: Context
) {
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    val artist = track.artists.joinToString(", ") { it.name }
    val duration = formatDuration(track.duration)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongPress)
            .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selectionMode) {
            Checkbox(checked = isSelected, onCheckedChange = { onClick() })
            Spacer(Modifier.width(4.dp))
        }
        ThumbImage(track.thumbs, Modifier.size(56.dp), minPx = 120)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = track.title,
                color = if (isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                fontSize = 16.sp,
                fontWeight = if (isPlaying) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = listOfNotNull(artist.takeIf { it.isNotBlank() }, duration).joinToString(" · "),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (isPlaying) {
            Icon(
                imageVector = Icons.Default.GraphicEq,
                contentDescription = "Playing",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(4.dp))
        }
        if (showDownloadedTick) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = "Downloaded",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(4.dp))
        }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Default.MoreVert, contentDescription = "More")
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Play next") }, onClick = {
                    menu = false
                    playback.addToQueue(track, next = true)
                })
                DropdownMenuItem(text = { Text("Add to queue") }, onClick = {
                    menu = false
                    playback.addToQueue(track, next = false)
                })
                val artistLink = track.artists.firstOrNull { !it.id.isNullOrBlank() }
                if (artistLink?.id != null) {
                    DropdownMenuItem(text = { Text("Go to artist") }, onClick = {
                        menu = false
                        onOpen(Target.Artist(artistLink.id!!))
                    })
                }
                track.album?.id?.takeIf { it.isNotBlank() }?.let { albumId ->
                    DropdownMenuItem(text = { Text("Go to album") }, onClick = {
                        menu = false
                        onOpen(Target.Album(albumId))
                    })
                }
                DropdownMenuItem(text = { Text("Favorite") }, onClick = {
                    menu = false
                    scope.launch {
                        try {
                            CoreClient.io { like(track.id, true) }
                            CoreClient.persistSession()
                            accountVm.notice("Added \"${track.title}\" to liked songs")
                        } catch (e: Exception) {
                            accountVm.notice(e.message ?: "Could not save favorite")
                        }
                    }
                })
                DropdownMenuItem(text = { Text("Download") }, onClick = {
                    menu = false
                    DownloadManager.download(context, track)
                })
                DropdownMenuItem(text = { Text("Share") }, onClick = {
                    menu = false
                    shareTrack(context, track)
                })
            }
        }
    }
}

@Composable
private fun ItemGrid(cards: List<Card>, onOpen: (Target) -> Unit) {
    if (cards.isEmpty()) {
        EmptyState("Nothing here yet.", "", {}) 
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        items(cards, key = { it.target.toString() }) { card ->
            CardItem(card = card, onClick = { onOpen(card.target) })
        }
    }
}

@Composable
private fun ArtistList(cards: List<Card>, onOpen: (Target) -> Unit) {
    if (cards.isEmpty()) {
        EmptyState("No artists yet.", "", {}) 
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(cards, key = { it.target.toString() }) { card ->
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
                    Text(card.title, color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (card.subtitle.isNotBlank()) {
                        Text(card.subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        item { Spacer(Modifier.height(80.dp)) }
    }
}

@Composable
private fun FolderList(items: List<Pair<String, List<Track>>>, onPlay: (List<Track>, Int) -> Unit) {
    if (items.isEmpty()) {
        EmptyState("Nothing here yet.", "", {}) 
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(items, key = { it.first }) { (name, tracks) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { if (tracks.isNotEmpty()) onPlay(tracks, 0) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                InitialAvatar(name = name, modifier = Modifier.size(48.dp), textSize = 18.sp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(name, color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${tracks.size} songs", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                }
            }
        }
        item { Spacer(Modifier.height(80.dp)) }
    }
}

@Composable
private fun AlbumGridFromTracks(items: List<Pair<String, List<Track>>>, onPlay: (List<Track>, Int) -> Unit) {
    if (items.isEmpty()) {
        EmptyState("No albums yet.", "", {}) 
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        items(items, key = { it.first }) { (name, tracks) ->
            val first = tracks.firstOrNull()
            Column(Modifier.clickable { if (tracks.isNotEmpty()) onPlay(tracks, 0) }) {
                if (first != null && first.thumbs.isNotEmpty()) {
                    ThumbImage(thumbs = first.thumbs, modifier = Modifier.fillMaxWidth().aspectRatio(1f), minPx = 240)
                } else {
                    Box(
                        modifier = Modifier.fillMaxWidth().aspectRatio(1f).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        InitialAvatar(name = name, modifier = Modifier.size(64.dp), textSize = 24.sp)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(name, color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("${tracks.size} songs", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun ArtistListFromGroups(items: List<Pair<String, List<Track>>>, onPlay: (List<Track>, Int) -> Unit) {
    if (items.isEmpty()) {
        EmptyState("No artists yet.", "", {}) 
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(items, key = { it.first }) { (name, tracks) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { if (tracks.isNotEmpty()) onPlay(tracks, 0) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                InitialAvatar(name = name, modifier = Modifier.size(52.dp), textSize = 20.sp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(name, color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${tracks.size} songs", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                }
            }
        }
        item { Spacer(Modifier.height(80.dp)) }
    }
}

@Composable
private fun EmptyState(text: String, action: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp, textAlign = TextAlign.Center)
        if (action.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            Button(onClick = onClick) { Text(action) }
        }
    }
}

@Composable
private fun HistoryDialog(
    libraryVm: LibraryViewModel,
    onPlay: (List<Track>, Int) -> Unit,
    onDismiss: () -> Unit
) {
    LaunchedEffect(Unit) { libraryVm.select(LibraryTab.HISTORY) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("History") },
        text = {
            when (val s = libraryVm.state) {
                is LoadState.Loading -> LoadingBox()
                is LoadState.Failed -> Text(s.message, color = MaterialTheme.colorScheme.error)
                is LoadState.Ready -> {
                    val tracks = (s.value as? LibraryContent.Tracks)?.items ?: emptyList()
                    LazyColumn(Modifier.height(360.dp)) {
                        itemsIndexed(tracks) { i, t ->
                            Text(
                                text = t.title,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onPlay(tracks, i) }
                                    .padding(vertical = 6.dp),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

enum class LibrarySortField(val label: String) {
    TITLE("Title"), ARTIST("Artist"), DURATION("Duration")
}

@Composable
private fun SignedOutPanel(busy: Boolean, onSignIn: () -> Unit, onPasteCookies: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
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
            text = "See your library, likes and listening history. Browsing and playing still work without an account.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onSignIn, enabled = !busy, shape = RoundedCornerShape(24.dp)) {
            if (busy) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                Spacer(Modifier.width(8.dp))
                Text("Signing in…")
            } else {
                Text("Sign in", fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(10.dp))
        TextButton(onClick = onPasteCookies, enabled = !busy) { Text("Use cookies from a browser") }
    }
}

@Composable
fun CookieDialog(onDismiss: () -> Unit, onSubmit: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Use cookies from a browser") },
        text = {
            Column {
                Text(
                    text = "Paste your YouTube cookies.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it; error = null },
                    label = { Text("Cookies") },
                    minLines = 3,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth()
                )
                if (error != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(text = error!!, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val header = CookieImport.toHeader(text)
                if (header == null) error = "No YouTube sign-in cookie found."
                else onSubmit(header)
            }) { Text("Sign in") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun ArtistAvatar(card: Card, modifier: Modifier, textSize: TextUnit) {
    val url = remember(card.thumbs) { thumbUrl(card.thumbs, 240) }
    if (url != null) {
        Box(modifier = modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)) {
            AsyncImage(model = url, contentDescription = card.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    } else {
        InitialAvatar(name = card.title, modifier = modifier, textSize = textSize)
    }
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
