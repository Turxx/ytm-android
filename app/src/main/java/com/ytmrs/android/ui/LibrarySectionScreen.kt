package com.ytmrs.android.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ytmrs.android.CoreClient
import com.ytmrs.android.downloads.DownloadManager
import com.ytmrs.android.downloads.DownloadedTrack
import com.ytmrs.android.local.LocalLibrary
import com.ytmrs.android.playback.PlaybackManager
import com.ytmrs.android.transfer.ImportedPlaylists
import com.ytmrs.core.Target
import com.ytmrs.core.Track
import kotlinx.coroutines.launch

/**
 * ONE shared composable for On this phone, YouTube Music, Downloaded and
 * Library section page. Same layout in both themes; only the surfaces differ.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibrarySectionScreen(
    source: LibSource,
    accountVm: AccountViewModel,
    libraryVm: LibraryViewModel,
    onBack: () -> Unit,
    onSignIn: () -> Unit,
    onOpen: (Target) -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    onOpenPlaylist: (LibraryPlaylistRef) -> Unit,
    onOpenSource: (LibSource) -> Unit,
    catalogVm: LibraryCatalogViewModel = viewModel()
) {
    val context = LocalContext.current
    val playback = remember { PlaybackManager.get(context) }
    val playbackState = playback.state
    val currentId = playbackState.current?.id
    val playing = playbackState.playing
    val scope = rememberCoroutineScope()
    val glass = isGlassTheme()

    val catalog by catalogVm.catalog.collectAsState()
    val account = accountVm.state
    val colors = rememberLibraryColors(null)

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) catalogVm.refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // On this phone: MediaStore audio permission (Android 13+ uses READ_MEDIA_AUDIO).
    val audioPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionDenied by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasAudioPermission = granted
        permissionDenied = !granted
        if (granted) LocalLibrary.startScan(context)
    }
    DisposableEffect(lifecycleOwner, audioPermission) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasAudioPermission = ContextCompat.checkSelfPermission(
                    context, audioPermission
                ) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var searchOpen by remember(source) { mutableStateOf(false) }
    var query by remember(source) { mutableStateOf("") }
    var showCookieDialog by remember { mutableStateOf(false) }
    var showNewPlaylistDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var sortMenuOpen by remember { mutableStateOf(false) }

    val initialTab = remember(source) { LibraryPrefs.loadTab(context, source) }
    val pagerState = rememberPagerState(initialPage = initialTab) { LibTab.values().size }
    val tab = LibTab.values()[pagerState.currentPage]

    var sortField by remember(source, tab) { mutableStateOf(LibraryPrefs.loadSortField(context, source, tab)) }
    var sortAsc by remember(source, tab) { mutableStateOf(LibraryPrefs.loadSortAsc(context, source, tab)) }
    LaunchedEffect(source, tab) { LibraryPrefs.saveTab(context, source, pagerState.currentPage) }
    LaunchedEffect(source, tab, sortField) { LibraryPrefs.saveSortField(context, source, tab, sortField) }
    LaunchedEffect(source, tab, sortAsc) { LibraryPrefs.saveSortAsc(context, source, tab, sortAsc) }

    // Load the matching YouTube Music tab when signed in.
    LaunchedEffect(account.signedIn, accountVm.revision) {
        if (account.signedIn) libraryVm.onAccountChanged(accountVm.revision)
        else libraryVm.reset()
    }
    LaunchedEffect(source, pagerState.currentPage, account.signedIn, accountVm.revision) {
        if (account.signedIn && source == LibSource.YOUTUBE) {
            libraryVm.select(mapLibTab(pagerState.currentPage))
        }
    }

    val ytmState = libraryVm.state
    val ytmContent = (ytmState as? LoadState.Ready)?.value
    val section = remember(source, catalog, ytmContent) {
        buildLibrarySection(source, catalog, ytmContent)
    }
    val signedOutYtm = source == LibSource.YOUTUBE && !account.signedIn
    val shown = remember(section, tab, query, sortField, sortAsc) {
        sortLibrarySection(filterLibrarySection(section, tab, query), tab, sortField, sortAsc)
    }
    val playable = shown.playableFor(tab)
    val signedOutPlaylists = if (signedOutYtm) savedPlaylistsFor(source, catalog) else emptyList()

    // Loading gate for the YouTube Music account page.
    val ytmLoading = source == LibSource.YOUTUBE && account.signedIn && ytmState is LoadState.Loading
    val ytmFailed = source == LibSource.YOUTUBE && account.signedIn && ytmState is LoadState.Failed

    var selected by remember(source) { mutableStateOf<MutableSet<String>>(mutableSetOf()) }
    val selectionMode = selected.isNotEmpty()

    val countLabel = when (tab) {
        LibTab.SONGS -> "${shown.songs.size} songs"
        LibTab.PLAYLISTS -> "${shown.playlists.size} playlists"
        LibTab.ALBUMS -> "${shown.albums.size} albums"
        LibTab.ARTISTS -> "${shown.artists.size} artists"
    }

    CompositionLocalProvider(LocalLibraryColors provides colors) {
        Box(Modifier.fillMaxSize()) {
            LibraryBackdrop(colors = colors, pageThumbs = null)
            Column(
                Modifier
                    .fillMaxSize()
                    .then(if (glass) Modifier.statusBarsPadding() else Modifier)
            ) {
                // Top bar: back, page name, search.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 8.dp, end = 8.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HeaderIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack)
                    if (searchOpen) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            modifier = Modifier
                                .weight(1f)
                                .then(
                                    if (glass) Modifier.glassRow(RoundedCornerShape(50))
                                    else Modifier
                                ),
                            placeholder = { Text("Search ${source.label}", color = Color.White.copy(alpha = 0.70f)) },
                            singleLine = true,
                            leadingIcon = {
                                Icon(Icons.Default.Search, contentDescription = null, tint = Color.White)
                            },
                            shape = RoundedCornerShape(50),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedBorderColor = Color.Transparent,
                                unfocusedBorderColor = Color.Transparent,
                                cursorColor = Color.White,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedPlaceholderColor = Color.White.copy(alpha = 0.7f),
                                unfocusedPlaceholderColor = Color.White.copy(alpha = 0.7f),
                                focusedLeadingIconColor = Color.White,
                                unfocusedLeadingIconColor = Color.White
                            )
                        )
                        HeaderIconButton(Icons.Default.Close, "Close search", {
                            searchOpen = false
                            query = ""
                        })
                    } else {
                        Text(
                            text = source.label,
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 4.dp),
                            color = Color.White,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        HeaderIconButton(Icons.Default.Search, "Search", { searchOpen = true })
                    }
                }

                // Item count, sort button, filled Play button and Shuffle button.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = countLabel,
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (source == LibSource.DOWNLOADED) {
                            Text(
                                text = "${formatBytes(catalog.downloadBytes)} used",
                                color = Color.White.copy(alpha = 0.70f),
                                fontSize = 12.sp,
                                maxLines = 1
                            )
                        }
                    }
                    Box {
                        HeaderIconButton(Icons.AutoMirrored.Rounded.Sort, "Sort", { sortMenuOpen = true })
                        DropdownMenu(
                            expanded = sortMenuOpen,
                            onDismissRequest = { sortMenuOpen = false },
                            containerColor = if (glass) colors.gradientBottom.copy(alpha = 0.97f)
                            else MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            val menuText = if (glass) Color.White else MaterialTheme.colorScheme.onSurface
                            for (f in LibrarySortField.values()) {
                                DropdownMenuItem(
                                    text = { Text(f.label, color = menuText) },
                                    onClick = {
                                        sortField = f
                                        sortMenuOpen = false
                                    },
                                    leadingIcon = {
                                        if (sortField == f) Icon(Icons.Default.Check, contentDescription = null, tint = menuText)
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(if (sortAsc) "Ascending" else "Descending", color = menuText) },
                                onClick = {
                                    sortAsc = !sortAsc
                                    sortMenuOpen = false
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (sortAsc) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
                                        contentDescription = null,
                                        tint = menuText
                                    )
                                }
                            )
                        }
                    }
                    if (playable.isNotEmpty()) {
                        Spacer(Modifier.width(6.dp))
                        Button(
                            onClick = {
                                selected = mutableSetOf()
                                onPlay(playable, 0)
                            },
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.accent,
                                contentColor = colors.onAccent
                            ),
                            modifier = Modifier.height(38.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Play", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .then(
                                    if (glass) Modifier.glassCircle()
                                    else Modifier
                                        .background(libraryCardColor(false), RoundedCornerShape(50))
                                )
                                .clickable {
                                    selected = mutableSetOf()
                                    onPlay(playable.shuffled(), 0)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shuffle,
                                contentDescription = "Shuffle",
                                tint = Color.White.copy(alpha = 0.95f),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }

                // Tabs: same layout in both themes, surfaces differ.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LibTab.values().forEachIndexed { index, item ->
                        val sel = pagerState.currentPage == index
                        val shape = RoundedCornerShape(50)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(36.dp)
                                .then(
                                    if (sel) Modifier
                                        .background(colors.accent, shape)
                                    else Modifier.libraryCard(shape, blur = false)
                                )
                                .clickable {
                                    if (pagerState.currentPage != index) {
                                        scope.launch { pagerState.animateScrollToPage(index) }
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = item.label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = if (sel) colors.onAccent else Color.White,
                                fontSize = 12.sp,
                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
                }

                if (selectionMode) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("${selected.size} selected", fontSize = 12.sp, color = Color.White.copy(alpha = 0.85f))
                        TextButton(onClick = {
                            val tracks = shown.playableFor(tab).filter { it.id in selected }
                            tracks.forEach { playback.addToQueue(it, next = true) }
                            selected = mutableSetOf()
                        }) { Text("Play next", fontSize = 12.sp, color = Color.White) }
                        TextButton(onClick = { showNewPlaylistDialog = true }) {
                            Text("Playlist", fontSize = 12.sp, color = Color.White)
                        }
                        TextButton(onClick = {
                            val tracks = shown.playableFor(tab).filter { it.id in selected }
                            tracks.forEach { DownloadManager.download(context, it) }
                            selected = mutableSetOf()
                        }) { Text("Download", fontSize = 12.sp, color = Color.White) }
                        TextButton(onClick = {
                            val tracks = shown.playableFor(tab).filter { it.id in selected }
                            scope.launch {
                                tracks.forEach { t ->
                                    if (LocalLibrary.isLocal(t.id)) {
                                        LocalLibrary.tracks.firstOrNull { LocalLibrary.toTrack(it).id == t.id }
                                            ?.let { LocalLibrary.remove(context, it) }
                                    } else if (t.id.startsWith(DownloadedTrack.PREFIX)) {
                                        DownloadManager.remove(context, t.id.removePrefix(DownloadedTrack.PREFIX))
                                    } else {
                                        runCatching { CoreClient.io { like(t.id, false) } }
                                    }
                                }
                                runCatching { LocalLibrary.refresh(context) }
                                catalogVm.refresh()
                                if (source == LibSource.YOUTUBE) libraryVm.retry()
                                selected = mutableSetOf()
                            }
                        }) { Text("Delete", fontSize = 12.sp, color = Color.White) }
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { selected = mutableSetOf() }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear selection", tint = Color.White)
                        }
                    }
                }

                Box(Modifier.weight(1f)) {
                    when {
                        signedOutYtm -> {
                            if (tab == LibTab.PLAYLISTS && signedOutPlaylists.isNotEmpty()) {
                                Column(Modifier.fillMaxSize()) {
                                    Spacer(Modifier.height(8.dp))
                                    LibSignInBanner(
                                        busy = account.busy,
                                        onSignIn = onSignIn,
                                        onPasteCookies = { showCookieDialog = true }
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    val listState = LibraryScrollMemory.list(source, tab)
                                    LazyColumn(
                                        state = listState,
                                        modifier = Modifier.weight(1f).fillMaxWidth(),
                                        contentPadding = PaddingValues(top = 2.dp, bottom = libraryBottomPadding()),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        items(shown.playlists, key = { it.key }) { entry ->
                                            LibPlaylistCard(
                                                entry = entry,
                                                onOpenTarget = onOpen,
                                                onOpenPlaylist = onOpenPlaylist,
                                                onPlay = onPlay,
                                                onRemoved = catalogVm::refresh
                                            )
                                        }
                                    }
                                }
                            } else {
                                SignedOutPanel(
                                    busy = account.busy,
                                    onSignIn = onSignIn,
                                    onPasteCookies = { showCookieDialog = true }
                                )
                            }
                        }
                        ytmLoading -> LibPlaceholderList(
                            modifier = if (tab == LibTab.ALBUMS) Modifier else Modifier
                        )
                        ytmFailed -> {
                            val message = ((ytmState as? LoadState.Failed)?.message).orEmpty()
                            LibEmptyState(
                                icon = Icons.Default.CloudOff,
                                title = "Could not load your library",
                                body = message.ifBlank { "Check your connection and try again." },
                                actionLabel = "Retry",
                                onAction = { libraryVm.retry() }
                            )
                        }
                        source == LibSource.LOCAL && !hasAudioPermission -> LibEmptyState(
                            icon = Icons.Default.MusicNote,
                            title = if (permissionDenied) "Music access was denied" else "Allow music access",
                            body = "The app needs access to audio files on this phone to show them here. It does not upload or share your files.",
                            actionLabel = if (permissionDenied) "Try again" else "Allow access",
                            onAction = { permissionLauncher.launch(audioPermission) }
                        )
                        else -> {
                            HorizontalPager(
                                state = pagerState,
                                modifier = Modifier.fillMaxSize()
                            ) { page ->
                                val pageTab = LibTab.values()[page]
                                val pageField = if (pageTab == tab) sortField else LibraryPrefs.loadSortField(context, source, pageTab)
                                val pageAsc = if (pageTab == tab) sortAsc else LibraryPrefs.loadSortAsc(context, source, pageTab)
                                val pageData = if (pageTab == tab) shown else sortLibrarySection(
                                    filterLibrarySection(section, pageTab, query), pageTab, pageField, pageAsc
                                )
                                SectionPageContent(
                                    source = source,
                                    tab = pageTab,
                                    data = pageData,
                                    query = query,
                                    catalog = catalog,
                                    ytmLoading = source == LibSource.YOUTUBE && account.signedIn && ytmState is LoadState.Loading,
                                    currentId = currentId,
                                    playing = playing,
                                    selected = selected,
                                    onToggleSelected = { id ->
                                        val next = selected.toMutableSet()
                                        if (id in next) next.remove(id) else next.add(id)
                                        selected = next
                                    },
                                    onLongPress = { id -> selected = (selected + id).toMutableSet() },
                                    accountVm = accountVm,
                                    onOpen = onOpen,
                                    onPlay = onPlay,
                                    onOpenPlaylist = onOpenPlaylist,
                                    onOpenSource = onOpenSource,
                                    onRemoved = catalogVm::refresh,
                                    onClearSearch = {
                                        query = ""
                                        if (!searchOpen) searchOpen = false
                                    },
                                    onScanPhone = {
                                        if (hasAudioPermission) LocalLibrary.startScan(context)
                                        else permissionLauncher.launch(audioPermission)
                                    },
                                    onRetryYtm = { libraryVm.retry() }
                                )
                            }
                        }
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
            AlbumAlertDialog(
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
                        val tracks = shown.playableFor(tab).filter { it.id in selected }
                        ImportedPlaylists.add(context, name, tracks)
                        selected = mutableSetOf()
                        newPlaylistName = ""
                        showNewPlaylistDialog = false
                        catalogVm.refresh()
                    }) { Text("Create") }
                },
                dismissButton = {
                    TextButton(onClick = { showNewPlaylistDialog = false }) { Text("Cancel") }
                }
            )
        }
    }
}

@Composable
private fun SectionPageContent(
    source: LibSource,
    tab: LibTab,
    data: LibrarySectionData,
    query: String,
    catalog: LibraryCatalog,
    ytmLoading: Boolean,
    currentId: String?,
    playing: Boolean,
    selected: Set<String>,
    onToggleSelected: (String) -> Unit,
    onLongPress: (String) -> Unit,
    accountVm: AccountViewModel,
    onOpen: (Target) -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    onOpenPlaylist: (LibraryPlaylistRef) -> Unit,
    onOpenSource: (LibSource) -> Unit,
    onRemoved: () -> Unit,
    onClearSearch: () -> Unit,
    onScanPhone: () -> Unit,
    onRetryYtm: () -> Unit
) {
    val context = LocalContext.current
    val selectionMode = selected.isNotEmpty()
    val bottom = libraryBottomPadding()
    val searching = query.isNotBlank()

    when (tab) {
        LibTab.SONGS -> {
            if (data.songs.isEmpty()) {
                val (title, body, action, onAction) = when {
                    searching -> Quad(
                        "No songs match \"$query\"",
                        "Try another spelling or clear the search.",
                        "Clear search",
                        onClearSearch
                    )
                    source == LibSource.DOWNLOADED -> Quad(
                        "No downloads yet",
                        "Download a song from its menu. It stays on this phone for offline play.",
                        "Browse YouTube Music",
                        { onOpenSource(LibSource.YOUTUBE) }
                    )
                    source == LibSource.LOCAL -> Quad(
                        "No music on this phone yet",
                        "Scan this phone for audio files. Short clips under 30 seconds are hidden.",
                        "Scan phone music",
                        onScanPhone
                    )
                    source == LibSource.YOUTUBE -> Quad(
                        "No liked songs yet",
                        "Songs you like on YouTube Music show up here.",
                        "Refresh",
                        onRetryYtm
                    )
                    else -> Quad(
                        "No songs yet",
                        "Scan this phone, sign in to YouTube Music or download a song.",
                        "Scan phone music",
                        onScanPhone
                    )
                }
                LibEmptyState(
                    icon = if (source == LibSource.DOWNLOADED) Icons.Default.DownloadDone else Icons.Default.MusicNote,
                    title = title,
                    body = body,
                    actionLabel = action,
                    onAction = onAction
                )
                return
            }
            val listState = LibraryScrollMemory.list(source, LibTab.SONGS)
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 4.dp, bottom = bottom)
            ) {
                itemsIndexed(
                    items = data.songs,
                    key = { _, t -> "song-${t.id}" },
                    contentType = { _, _ -> "song" }
                ) { index, track ->
                    val isSelected = track.id in selected
                    LibSongRow(
                        track = track,
                        isCurrent = track.id == currentId,
                        playing = playing,
                        accountVm = accountVm,
                        source = source,
                        onOpen = onOpen,
                        onClick = {
                            if (selectionMode) onToggleSelected(track.id)
                            else onPlay(data.songs, index)
                        },
                        selected = isSelected,
                        selectionMode = selectionMode,
                        showDownloadedTick = source != LibSource.LOCAL &&
                            DownloadManager.isDownloaded(context, track.id),
                        onLongClick = { onLongPress(track.id) },
                        onRemoveDownload = if (source == LibSource.DOWNLOADED || DownloadManager.isDownloaded(context, track.id)) {
                            {
                                DownloadManager.remove(context, track.id.removePrefix(DownloadedTrack.PREFIX))
                            }
                        } else null
                    )
                }
            }
        }

        LibTab.PLAYLISTS -> {
            if (data.playlists.isEmpty()) {
                val (title, body, action, onAction) = when {
                    searching -> Quad(
                        "No playlists match \"$query\"",
                        "Try another spelling or clear the search.",
                        "Clear search",
                        onClearSearch
                    )
                    source == LibSource.LOCAL -> Quad(
                        "No playlists on this phone",
                        "Add a folder or import files to group your local songs.",
                        "Scan phone music",
                        onScanPhone
                    )
                    source == LibSource.DOWNLOADED -> Quad(
                        "No downloaded playlists",
                        "Import a Spotify playlist or download a song to see it here.",
                        "Browse YouTube Music",
                        { onOpenSource(LibSource.YOUTUBE) }
                    )
                    else -> Quad(
                        "No playlists yet",
                        "Import a Spotify playlist to start one.",
                        "Refresh",
                        { onOpenSource(source) }
                    )
                }
                LibEmptyState(
                    icon = Icons.Rounded.LibraryMusic,
                    title = title,
                    body = body,
                    actionLabel = action,
                    onAction = onAction
                )
                return
            }
            val listState = LibraryScrollMemory.list(source, LibTab.PLAYLISTS)
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 4.dp, bottom = bottom),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(data.playlists, key = { it.key }) { entry ->
                    LibPlaylistCard(
                        entry = entry,
                        onOpenTarget = onOpen,
                        onOpenPlaylist = onOpenPlaylist,
                        onPlay = onPlay,
                        onRemoved = onRemoved
                    )
                }
            }
        }

        LibTab.ALBUMS -> {
            if (data.albums.isEmpty()) {
                val (title, body, action, onAction) = when {
                    searching -> Quad(
                        "No albums match \"$query\"",
                        "Try another spelling or clear the search.",
                        "Clear search",
                        onClearSearch
                    )
                    source == LibSource.LOCAL -> Quad(
                        "No albums on this phone",
                        "Scan this phone for audio files with album tags.",
                        "Scan phone music",
                        onScanPhone
                    )
                    source == LibSource.DOWNLOADED -> Quad(
                        "No downloaded albums",
                        "Download a song and its album shows up here.",
                        "Browse YouTube Music",
                        { onOpenSource(LibSource.YOUTUBE) }
                    )
                    else -> Quad(
                        "No albums yet",
                        "Albums from your library show up here.",
                        "Browse YouTube Music",
                        { onOpenSource(LibSource.YOUTUBE) }
                    )
                }
                LibEmptyState(
                    icon = Icons.Default.MusicNote,
                    title = title,
                    body = body,
                    actionLabel = action,
                    onAction = onAction
                )
                return
            }
            val gridState = LibraryScrollMemory.grid(source, LibTab.ALBUMS)
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                state = gridState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = bottom),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(data.albums, key = { it.key }) { entry ->
                    LibAlbumCard(entry = entry, onOpenTarget = onOpen, onPlay = onPlay)
                }
            }
        }

        LibTab.ARTISTS -> {
            if (data.artists.isEmpty()) {
                val (title, body, action, onAction) = when {
                    searching -> Quad(
                        "No artists match \"$query\"",
                        "Try another spelling or clear the search.",
                        "Clear search",
                        onClearSearch
                    )
                    source == LibSource.LOCAL -> Quad(
                        "No artists on this phone",
                        "Scan this phone for audio files with artist tags.",
                        "Scan phone music",
                        onScanPhone
                    )
                    source == LibSource.DOWNLOADED -> Quad(
                        "No downloaded artists",
                        "Download a song and its artist shows up here.",
                        "Browse YouTube Music",
                        { onOpenSource(LibSource.YOUTUBE) }
                    )
                    else -> Quad(
                        "No artists yet",
                        "Artists from your library show up here.",
                        "Browse YouTube Music",
                        { onOpenSource(LibSource.YOUTUBE) }
                    )
                }
                LibEmptyState(
                    icon = Icons.Default.MusicNote,
                    title = title,
                    body = body,
                    actionLabel = action,
                    onAction = onAction
                )
                return
            }
            val listState = LibraryScrollMemory.list(source, LibTab.ARTISTS)
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 4.dp, bottom = bottom),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(data.artists, key = { it.key }) { entry ->
                    LibArtistRow(entry = entry, onOpenTarget = onOpen, onPlay = onPlay)
                }
            }
        }
    }
}

private data class Quad(val title: String, val body: String, val action: String, val onAction: () -> Unit)
