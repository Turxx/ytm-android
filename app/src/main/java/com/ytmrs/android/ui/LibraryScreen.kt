package com.ytmrs.android.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.ytmrs.android.local.LocalLibrary
import com.ytmrs.android.playback.PlaybackManager
import com.ytmrs.android.transfer.ImportedPlaylists
import com.ytmrs.core.Target
import com.ytmrs.core.Track
import kotlinx.coroutines.launch

/**
 * Library home: title with search, add and account buttons, three large
 * source cards.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    accountVm: AccountViewModel,
    libraryVm: LibraryViewModel,
    playback: PlaybackManager,
    onSignIn: () -> Unit,
    onOpen: (Target) -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    onOpenImport: () -> Unit = {},
    onOpenSource: (LibSource) -> Unit = {},
    onOpenPlaylist: (LibraryPlaylistRef) -> Unit = {},
    onHome: () -> Unit = {},
    catalogVm: LibraryCatalogViewModel = viewModel()
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val account = accountVm.state
    val glass = isGlassTheme()
    val catalog by catalogVm.catalog.collectAsState()
    val colors = rememberLibraryColors(null)

    var query by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    var showPlusSheet by remember { mutableStateOf(false) }
    var showAccountSheet by remember { mutableStateOf(false) }
    var showCookieDialog by remember { mutableStateOf(false) }
    var showNewPlaylistDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var showHistoryDialog by remember { mutableStateOf(false) }
    var signOutConfirm by remember { mutableStateOf(false) }
    var scanDenied by remember { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) catalogVm.refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val audioPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    val scanPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            scanDenied = false
            LocalLibrary.startScan(context)
        } else {
            scanDenied = true
        }
    }
    val startPhoneScan: () -> Unit = {
        if (ContextCompatCheck(context, audioPermission)) {
            LocalLibrary.startScan(context)
        } else {
            scanPermissionLauncher.launch(audioPermission)
        }
    }
    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            LocalLibrary.addTree(context, uri)
            LocalLibrary.startScan(context)
        }
    }
    val musicPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            uris.forEach { uri ->
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
            }
            LocalLibrary.addFiles(context, uris)
            LocalLibrary.startScan(context)
        }
    }

    LaunchedEffect(account.signedIn, accountVm.revision) {
        if (account.signedIn) libraryVm.onAccountChanged(accountVm.revision)
        else libraryVm.reset()
    }
    // Liked songs are used for the YouTube Music card count and collage.
    LaunchedEffect(account.signedIn, account.restored) {
        if (account.signedIn && libraryVm.tab != LibraryTab.SONGS) libraryVm.select(LibraryTab.SONGS)
    }

    val ytmState = libraryVm.state
    val ytmSongs: List<Track> = ((ytmState as? LoadState.Ready)?.value as? LibraryContent.Tracks)?.items.orEmpty()
    val importedAll = remember(catalog) { savedPlaylistsFor(LibSource.YOUTUBE, catalog) }
    val searchSongs = remember(catalog, ytmSongs) {
        (catalog.downloadTracks + catalog.localSongTracks + catalog.imported.flatMap { it.tracks } + ytmSongs)
            .distinctBy { it.id }
    }

    val localCount = catalog.localTracks.size
    val downloadedCount = catalog.downloads.size
    val ytmCardSubtitle = when {
        !account.signedIn -> "Sign in to see your songs"
        ytmState is LoadState.Loading -> "Loading…"
        ytmState is LoadState.Failed -> "Could not load · tap to retry"
        else -> "${ytmSongs.size} songs"
    }
    val ytmCollage = remember(ytmSongs, importedAll) {
        coverThumbs(ytmSongs + importedAll.flatMap { it.tracks })
    }

    CompositionLocalProvider(LocalLibraryColors provides colors) {
        Box(Modifier.fillMaxSize()) {
            LibraryBackdrop(colors = colors, pageThumbs = null)
            Column(
                Modifier
                    .fillMaxSize()
                    .then(if (glass) Modifier.statusBarsPadding() else Modifier)
            ) {
                // Header: title, search, add and account buttons.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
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
                            placeholder = { Text("Search library", color = Color.White.copy(alpha = 0.7f)) },
                            singleLine = true,
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = Color.White) },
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
                        IconButton(onClick = onHome, modifier = Modifier.size(48.dp)) {
                            SpotifyHomeIcon(
                                modifier = Modifier.size(26.dp),
                                tint = Color.White
                            )
                        }
                        Text(
                            text = "Library",
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 0.dp),
                            color = Color.White,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold
                        )
                        HeaderIconButton(Icons.Default.Search, "Search", { searchOpen = true })
                        HeaderIconButton(Icons.Default.Add, "Add", { showPlusSheet = true })
                        if (glass) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .clickable { showAccountSheet = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier.size(40.dp).glassCircle(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (!account.account?.photo.isNullOrBlank()) {
                                        AsyncImage(
                                            model = account.account?.photo,
                                            contentDescription = "Account",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.size(32.dp).clip(CircleShape)
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.AccountCircle,
                                            contentDescription = "Account",
                                            tint = Color.White
                                        )
                                    }
                                }
                            }
                        } else {
                            IconButton(onClick = { showAccountSheet = true }) {
                                if (!account.account?.photo.isNullOrBlank()) {
                                    AsyncImage(
                                        model = account.account?.photo,
                                        contentDescription = "Account",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(32.dp).clip(CircleShape)
                                    )
                                } else {
                                    Icon(Icons.Default.AccountCircle, contentDescription = "Account", tint = Color.White)
                                }
                            }
                        }
                    }
                }

                val homeQuery = query.trim()
                if (searchOpen && homeQuery.isNotEmpty()) {
                    // Search across all sources.
                    val matchSongs = remember(searchSongs, homeQuery) {
                        val q = homeQuery
                        searchSongs.filter { t ->
                            t.title.contains(q, true) || t.artists.any { a -> a.name.contains(q, true) }
                        }
                    }
                    val matchPlaylists = remember(importedAll, homeQuery) {
                        val q = homeQuery
                        importedAll.filter { p ->
                            p.title.contains(q, true) ||
                                p.tracks.any { t -> t.title.contains(q, true) || t.artists.any { a -> a.name.contains(q, true) } }
                        }
                    }
                    if (matchSongs.isEmpty() && matchPlaylists.isEmpty()) {
                        LibEmptyState(
                            icon = Icons.Default.Search,
                            title = "No results for \"$homeQuery\"",
                            body = "Try another spelling or open a source page to search inside it.",
                            actionLabel = "Clear search",
                            onAction = { query = "" }
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(top = 6.dp, bottom = libraryBottomPadding())
                        ) {
                            if (matchSongs.isNotEmpty()) {
                                item(key = "h-songs") {
                                    Text(
                                        text = "Songs",
                                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                                        color = Color.White.copy(alpha = 0.75f),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        letterSpacing = 1.sp
                                    )
                                }
                                itemsIndexed(matchSongs, key = { _, t -> "hs-${t.id}" }) { index, track ->
                                    LibSongRow(
                                        track = track,
                                        isCurrent = track.id == playback.state.current?.id,
                                        playing = playback.state.playing,
                                        accountVm = accountVm,
                                        source = LibSource.YOUTUBE,
                                        onOpen = onOpen,
                                        onClick = { onPlay(matchSongs, index) },
                                        showDownloadedTick = com.ytmrs.android.downloads.DownloadManager.isDownloaded(context, track.id)
                                    )
                                }
                            }
                            if (matchPlaylists.isNotEmpty()) {
                                item(key = "h-playlists") {
                                    Text(
                                        text = "Playlists",
                                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 6.dp),
                                        color = Color.White.copy(alpha = 0.75f),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        letterSpacing = 1.sp
                                    )
                                }
                                items(matchPlaylists, key = { "hp-${it.key}" }) { entry ->
                                    Box(Modifier.padding(bottom = 10.dp)) {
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
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 8.dp, bottom = libraryBottomPadding()),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        item(key = "card-local") {
                            Box(Modifier.padding(horizontal = 20.dp)) {
                                SourceCard(
                                    title = "On this phone",
                                    subtitle = "$localCount songs",
                                    icon = Icons.Rounded.PhoneAndroid,
                                    thumbs = remember(catalog) { coverThumbs(catalog.localSongTracks) },
                                    onClick = { onOpenSource(LibSource.LOCAL) }
                                )
                            }
                        }
                        item(key = "card-ytm") {
                            Box(Modifier.padding(horizontal = 20.dp)) {
                                SourceCard(
                                    title = "YouTube Music",
                                    subtitle = ytmCardSubtitle,
                                    icon = Icons.Rounded.LibraryMusic,
                                    thumbs = ytmCollage,
                                    onClick = {
                                        if (account.signedIn && ytmState is LoadState.Failed) libraryVm.retry()
                                        onOpenSource(LibSource.YOUTUBE)
                                    }
                                )
                            }
                        }
                        item(key = "card-downloaded") {
                            Box(Modifier.padding(horizontal = 20.dp)) {
                                SourceCard(
                                    title = "Downloaded",
                                    subtitle = "$downloadedCount songs",
                                    icon = Icons.Default.DownloadDone,
                                    thumbs = remember(catalog) { coverThumbs(catalog.downloadTracks) },
                                    onClick = { onOpenSource(LibSource.DOWNLOADED) }
                                )
                            }
                        }
                        if (importedAll.isNotEmpty()) {
                            item(key = "saved-playlists-header") {
                                Text(
                                    text = "Your playlists",
                                    modifier = Modifier.padding(horizontal = 20.dp),
                                    color = Color.White.copy(alpha = 0.75f),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 1.sp
                                )
                            }
                            items(importedAll, key = { "saved-${it.key}" }) { entry ->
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
                }
            }
        }

        if (showPlusSheet) {
            AppBottomSheet(
                onDismissRequest = { showPlusSheet = false },
                containerColor = sheetContainerColor(),
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                dragHandle = if (glass) null else { { DefaultSheetDragHandle() } }
            ) {
                GlassBottomSheetContent {
                    Column(
                        Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Add", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        SheetAction("Import music") {
                            showPlusSheet = false
                            musicPicker.launch(arrayOf("audio/*"))
                        }
                        SheetAction("Add folder") {
                            showPlusSheet = false
                            folderPicker.launch(null)
                        }
                        SheetAction("Scan phone music") {
                            showPlusSheet = false
                            startPhoneScan()
                        }
                        SheetAction("Import playlist") {
                            showPlusSheet = false
                            onOpenImport()
                        }
                        SheetAction("New playlist") {
                            showPlusSheet = false
                            showNewPlaylistDialog = true
                        }
                    }
                }
            }
        }

        if (scanDenied) {
            AlbumAlertDialog(
                onDismissRequest = { scanDenied = false },
                title = { Text("Allow music access") },
                text = { Text("The app needs access to audio files on this phone to scan your music. It does not upload or share your files.") },
                confirmButton = {
                    TextButton(onClick = {
                        scanDenied = false
                        scanPermissionLauncher.launch(audioPermission)
                    }) { Text("Allow") }
                },
                dismissButton = {
                    TextButton(onClick = { scanDenied = false }) { Text("Not now") }
                }
            )
        }

        if (showAccountSheet) {
            AppBottomSheet(
                onDismissRequest = { showAccountSheet = false },
                containerColor = sheetContainerColor(),
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                dragHandle = if (glass) null else { { DefaultSheetDragHandle() } }
            ) {
                GlassBottomSheetContent {
                    Column(
                        Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(account.account?.name ?: "Account", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        if (!account.signedIn) {
                            SheetAction("Sign in") {
                                showAccountSheet = false
                                onSignIn()
                            }
                            SheetAction("Use cookies from a browser") {
                                showAccountSheet = false
                                showCookieDialog = true
                            }
                        } else {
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
                        ImportedPlaylists.add(context, name, emptyList())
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

        if (signOutConfirm) {
            AlbumAlertDialog(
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
}

private fun ContextCompatCheck(context: Context, permission: String): Boolean =
    androidx.core.content.ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

@Composable
private fun SourceCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    thumbs: List<com.ytmrs.core.Thumb>,
    onClick: () -> Unit
) {
    val colors = LocalLibraryColors.current
    val accent = readableAccent(colors.accent, libraryCardColor(true))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(112.dp)
            .libraryCard(RoundedCornerShape(20.dp), strong = true, blur = true, shadow = true)
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(26.dp)
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = title,
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = Color.White.copy(alpha = 0.72f),
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(12.dp))
        CoverCollage(
            thumbs = thumbs,
            modifier = Modifier.size(84.dp),
            corner = 12.dp
        )
    }
}

@Composable
private fun SheetAction(label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Text(label, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
internal fun SignedOutPanel(busy: Boolean, onSignIn: () -> Unit, onPasteCookies: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Default.AccountCircle,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.72f),
            modifier = Modifier.size(76.dp)
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = "Sign in to YouTube Music",
            color = Color.White,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "See your library, likes and listening history. Browsing and playing still work without an account.",
            color = Color.White.copy(alpha = 0.74f),
            fontSize = 14.sp,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = onSignIn,
            enabled = !busy,
            shape = RoundedCornerShape(50),
            colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                containerColor = LocalLibraryColors.current.accent,
                contentColor = LocalLibraryColors.current.onAccent
            )
        ) {
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = LocalLibraryColors.current.onAccent
                )
                Spacer(Modifier.width(8.dp))
                Text("Signing in…")
            } else {
                Text("Sign in", fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(10.dp))
        TextButton(onClick = onPasteCookies, enabled = !busy) {
            Text("Use cookies from a browser", color = Color.White.copy(alpha = 0.86f))
        }
    }
}

@Composable
fun CookieDialog(onDismiss: () -> Unit, onSubmit: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlbumAlertDialog(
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
                val header = com.ytmrs.android.CookieImport.toHeader(text)
                if (header == null) error = "No YouTube sign-in cookie found."
                else onSubmit(header)
            }) { Text("Sign in") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun HistoryDialog(
    libraryVm: LibraryViewModel,
    onPlay: (List<Track>, Int) -> Unit,
    onDismiss: () -> Unit
) {
    LaunchedEffect(Unit) { libraryVm.select(LibraryTab.HISTORY) }
    AlbumAlertDialog(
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
