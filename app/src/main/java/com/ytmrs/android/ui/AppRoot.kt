package com.ytmrs.android.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ytmrs.android.OnboardingPrefs
import com.ytmrs.android.SignInActivity
import com.ytmrs.android.SignInResult
import com.ytmrs.android.playback.PlaybackManager
import com.ytmrs.android.transfer.SpotifyPlaylist
import com.ytmrs.core.Target
import com.ytmrs.core.Track
import kotlinx.coroutines.launch

sealed interface Screen {
    data object Home : Screen
    data object Search : Screen
    data object Library : Screen
    data object Settings : Screen
    data object ImportPlaylist : Screen
    data object Jellyfin : Screen
    data class Collection(val id: String, val isAlbum: Boolean) : Screen
    data class Artist(val id: String) : Screen
    data class LibrarySource(val source: LibSource) : Screen
    data class LibraryPlaylist(val ref: LibraryPlaylistRef) : Screen
}

@Composable
private fun ReconnectBanner(onClick: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            Text(
                text = "Your YouTube sign-in needs to be renewed. Your account and local data are kept.",
                color = MaterialTheme.colorScheme.onErrorContainer,
                fontSize = 13.sp
            )
            TextButton(onClick = onClick) {
                Text("Reconnect", color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
    }
}

@Composable
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
fun AppRoot() {
    val homeVm: HomeViewModel = viewModel()
    val searchVm: SearchViewModel = viewModel()
    val accountVm: AccountViewModel = viewModel()
    val libraryVm: LibraryViewModel = viewModel()
    val context = LocalContext.current
    val playback = remember { PlaybackManager.get(context) }

    val backStack = remember { mutableStateListOf<Screen>(Screen.Home) }
    val current = backStack.last()
    val snackbarHost = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var nowPlaying by remember { mutableStateOf(false) }
    var askedNotifications by remember { mutableStateOf(false) }
    var updateInfo by remember { mutableStateOf<com.ytmrs.android.UpdateChecker.UpdateInfo?>(null) }
    var onboardingDone by remember { mutableStateOf<Boolean?>(null) }
    var onboardingSpotify by remember { mutableStateOf<SpotifyPlaylist?>(null) }
    var showRecognize by remember { mutableStateOf(false) }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    val askNotificationPermission: () -> Unit = {
        if (!askedNotifications && Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            askedNotifications = true
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val signInLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val cookie = SignInResult.take()
        if (result.resultCode == Activity.RESULT_OK && cookie != null) {
            accountVm.signIn(cookie)
            scope.launch { OnboardingPrefs.setDone(context) }
            onboardingDone = true
        } else {
            accountVm.notice(
                if (onboardingDone == false) "Sign-in was closed. Try again, or paste cookies from a browser."
                else "Sign-in was closed. You are still signed out."
            )
        }
    }

    val onSignIn: () -> Unit = {
        signInLauncher.launch(Intent(context, SignInActivity::class.java))
    }

    val onPlay: (List<Track>, Int) -> Unit = { tracks, index ->
        val pick = tracks.getOrNull(index)
        if (pick != null && com.ytmrs.android.jam.JamManager.isGuest()) {
            // In a Listen Together room, guests ask the host to add the song.
            com.ytmrs.android.jam.JamManager.requestAdd(pick, next = false)
            accountVm.notice("Asked the host to add: ${pick.title}")
        } else {
            askNotificationPermission()
            val source = when (val s = backStack.last()) {
                is Screen.Home -> "Home"
                is Screen.Search -> "Search"
                is Screen.Library -> "Library"
                is Screen.ImportPlaylist -> "Imported playlist"
                is Screen.Collection -> if (s.isAlbum) "Album" else "Playlist"
                is Screen.Artist -> "Artist"
                is Screen.Jellyfin -> "Jellyfin"
                is Screen.LibrarySource -> s.source.label
                is Screen.LibraryPlaylist -> "Library playlist"
                Screen.Settings -> "YouTube Music"
            }
            playback.play(tracks, index, source)
        }
    }

    val openTarget: (Target) -> Unit = { target ->
        when (target) {
            is Target.Song -> onPlay(listOf(target.v1), 0)
            is Target.Album -> backStack.add(Screen.Collection(target.v1, true))
            is Target.Playlist -> backStack.add(Screen.Collection(target.v1, false))
            is Target.Artist -> backStack.add(Screen.Artist(target.v1))
        }
    }

    val goBack: () -> Unit = {
        if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
    }

    val playbackState = playback.state
    val density = LocalDensity.current
    var miniPlayerHeightPx by remember { mutableIntStateOf(0) }
    var navBarHeightPx by remember { mutableIntStateOf(0) }
    val navBottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val navBarHeightDp = with(density) { navBarHeightPx.toDp() }
    val nowPlayingBottomReserved = if (playbackState.current != null) {
        with(density) { miniPlayerHeightPx.toDp() } + 12.dp + navBottomInset
    } else 0.dp
    LaunchedEffect(playbackState.error) {
        val message = playbackState.error ?: return@LaunchedEffect
        scope.launch {
            snackbarHost.currentSnackbarData?.dismiss()
            snackbarHost.showSnackbar(message)
        }
        playback.consumeError()
    }
    LaunchedEffect(accountVm.message) {
        val message = accountVm.message ?: return@LaunchedEffect
        scope.launch {
            snackbarHost.currentSnackbarData?.dismiss()
            snackbarHost.showSnackbar(message)
        }
        accountVm.consumeMessage()
    }
    LaunchedEffect(accountVm.revision) {
        // A finished restore, sign-in or sign-out may change the Home feed.
        if (accountVm.state.restored) homeVm.onAccountChanged()
    }
    LaunchedEffect(playbackState.current?.id) {
        if (playbackState.current == null) nowPlaying = false
    }
    LaunchedEffect(Unit) {
        onboardingDone = !OnboardingPrefs.shouldShow(context)
        updateInfo = com.ytmrs.android.UpdateChecker.check()
    }

    val showPanda by androidx.compose.runtime.produceState<Boolean?>(null) {
        com.ytmrs.android.PandaPrefs.showFlow(context).collect { value = it }
    }
    val companion by androidx.compose.runtime.produceState<String?>(null) {
        com.ytmrs.android.PandaPrefs.companionFlow(context).collect { value = it }
    }
    val updateDownloadState by com.ytmrs.android.UpdateChecker.downloadState.collectAsState()
    // Auto-install as soon as the download finishes, even when the dialog is hidden.
    LaunchedEffect(updateDownloadState) {
        val ready = updateDownloadState as? com.ytmrs.android.UpdateChecker.DownloadState.Ready
        if (ready != null) {
            com.ytmrs.android.UpdateChecker.install(context, ready.file)
        }
    }

    BackHandler(enabled = backStack.size > 1 && !nowPlaying, onBack = goBack)

    // Now Playing draws its own background, so skip this copy while it is open.
    val dynamicWall = playbackState.current?.takeIf {
        !nowPlaying && DynamicBackgroundPrefs.enabled(context)
    }
    val miniSheets = remember { MiniSheetState() }
    LaunchedEffect(nowPlaying) { if (nowPlaying) miniSheets.closeAll() }
    BackHandler(enabled = miniSheets.queueOpen || miniSheets.volumeOpen) { miniSheets.closeAll() }

    val onboardingReady = onboardingDone
    if (onboardingReady == null) {
        Box(Modifier.fillMaxSize())
        return
    }
    if (!onboardingReady) {
        val finishWelcome: () -> Unit = {
            scope.launch { OnboardingPrefs.setDone(context) }
            onboardingDone = true
            onboardingSpotify = null
        }
        Box(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            val picked = onboardingSpotify
            if (picked != null) {
                ImportPlaylistScreen(
                    playback = playback,
                    onBack = { onboardingSpotify = null },
                    initialSpotifyPlaylist = picked,
                    onPlaylistSaved = {
                        finishWelcome()
                        backStack.clear()
                        backStack.add(Screen.Library)
                    }
                )
            } else {
                WelcomeScreen(
                    onSignInYouTube = onSignIn,
                    onSkip = { finishWelcome() },
                    onOpenPublicLinkImport = {
                        finishWelcome()
                        backStack.clear()
                        backStack.add(Screen.Home)
                        backStack.add(Screen.ImportPlaylist)
                    },
                    onPickSpotifyPlaylist = { onboardingSpotify = it }
                )
            }
        }
        return
    }

    val onTabRoot = current == Screen.Home || current == Screen.Search ||
        current == Screen.Library || current == Screen.Settings
    val isGlassRoot = LocalThemeStyle.current == AppThemeStyle.GLASS
    val detailPage = current is Screen.Artist || current is Screen.Collection
    // Glass tab pages: height of both floating bars plus the navigation bar inset.
    val tabBottomReserved = if (isGlassRoot) {
        navBottomInset + navBarHeightDp + 12.dp +
            if (playbackState.current != null) {
                with(density) { miniPlayerHeightPx.toDp() } + 8.dp
            } else 0.dp
    } else {
        navBarHeightDp + 12.dp +
            if (playbackState.current != null) {
                with(density) { miniPlayerHeightPx.toDp() } + 32.dp
            } else 0.dp
    }
    val bottomInsetRoot = if (isGlassRoot) {
        (if (playbackState.current != null) 60.dp else 0.dp) +
            (if (onTabRoot) 56.dp else 0.dp) + 18.dp
    } else 0.dp
    CompositionLocalProvider(
        LocalBottomInset provides bottomInsetRoot,
        LocalNowPlayingBottomReserved provides nowPlayingBottomReserved,
        LocalTabBottomReserved provides tabBottomReserved,
        LocalMiniSheets provides miniSheets
    ) {
    val goToTab: (Screen) -> Unit = { target ->
        if (current != target) {
            backStack.clear()
            backStack.add(target)
        }
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // Glass Library pages draw their own artwork backdrop.
        val libraryBackdropPage = current is Screen.Library ||
            current is Screen.LibrarySource || current is Screen.LibraryPlaylist
        Box(Modifier.fillMaxSize()) {
            AppBackground(Modifier.fillMaxSize())
            // Glass Library pages draw their own moving artwork backdrop.
            if (dynamicWall != null && !(isGlassRoot && libraryBackdropPage)) {
                DynamicBackground(
                    thumbs = dynamicWall.thumbs,
                    playing = playbackState.playing,
                    modifier = Modifier.fillMaxSize(),
                    glass = isGlassRoot
                )
            }
        Scaffold(
            containerColor = Color.Transparent,
            snackbarHost = { SnackbarHost(snackbarHost) },
            bottomBar = {
                if (LocalThemeStyle.current != AppThemeStyle.GLASS) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (playbackState.current != null) {
                        Box(
                            Modifier
                                .padding(
                                    start = 12.dp,
                                    end = 12.dp,
                                    top = 8.dp,
                                    bottom = 8.dp
                                )
                                .shadow(12.dp, RoundedCornerShape(26.dp), clip = false)
                                .clip(RoundedCornerShape(26.dp))
                                .background(Color(0xCC141416))
                        ) {
                            Box(Modifier.onSizeChanged { miniPlayerHeightPx = it.height }) {
                                MiniPlayer(playback, onExpand = { nowPlaying = true })
                            }
                        }
                    }
                    if (onTabRoot) {
                        Box(Modifier.fillMaxWidth().onSizeChanged { navBarHeightPx = it.height }) {
                            SpotifyNavBar(
                                current = current,
                                onSelect = goToTab,
                                onRecognize = { showRecognize = true }
                            )
                        }
                    }
                }
                }
            }
        ) { padding ->
            Column(
                Modifier
                    .fillMaxSize()
                    .then(
                        when {
                            // Glass Library pages draw their backdrop behind the status bar.
                            libraryBackdropPage && isGlassRoot -> Modifier
                            detailPage -> Modifier
                            isGlassRoot -> Modifier.padding(top = padding.calculateTopPadding())
                            current == Screen.Home -> Modifier.padding(top = padding.calculateTopPadding())
                            else -> Modifier.padding(padding)
                        }
                    )
            ) {
                if (accountVm.state.signedIn && accountVm.state.needsReconnect) {
                    ReconnectBanner(onClick = onSignIn)
                }
                Box(Modifier.fillMaxWidth().weight(1f)) {
                when (val screen = current) {
                    is Screen.Home -> HomeScreen(homeVm, onOpen = openTarget, onPlay = onPlay)
                    is Screen.Search -> SearchScreen(searchVm, onOpen = openTarget, onPlay = onPlay)
                    is Screen.Library -> LibraryScreen(
                        accountVm = accountVm,
                        libraryVm = libraryVm,
                        playback = playback,
                        onSignIn = onSignIn,
                        onOpen = openTarget,
                        onPlay = onPlay,
                        onOpenImport = { backStack.add(Screen.ImportPlaylist) },
                        onOpenSource = { source -> backStack.add(Screen.LibrarySource(source)) },
                        onOpenPlaylist = { ref -> backStack.add(Screen.LibraryPlaylist(ref)) },
                        onHome = { goToTab(Screen.Home) }
                    )
                    is Screen.LibrarySource -> key(screen.source) {
                        LibrarySectionScreen(
                            source = screen.source,
                            accountVm = accountVm,
                            libraryVm = libraryVm,
                            onBack = goBack,
                            onSignIn = onSignIn,
                            onOpen = openTarget,
                            onPlay = onPlay,
                            onOpenPlaylist = { ref -> backStack.add(Screen.LibraryPlaylist(ref)) },
                            onOpenSource = { next ->
                                if (backStack.isNotEmpty()) backStack.removeAt(backStack.lastIndex)
                                backStack.add(Screen.LibrarySource(next))
                            }
                        )
                    }
                    is Screen.LibraryPlaylist -> key(screen.ref) {
                        LibraryPlaylistScreen(
                            ref = screen.ref,
                            accountVm = accountVm,
                            onBack = goBack,
                            onOpen = openTarget,
                            onPlay = onPlay
                        )
                    }
                    is Screen.Settings -> SettingsScreen(
                        homeVm = homeVm,
                        onOpenJellyfin = { backStack.add(Screen.Jellyfin) }
                    )
                    is Screen.Jellyfin -> JellyfinScreen(
                        playback = playback,
                        onBack = goBack
                    )
                    is Screen.ImportPlaylist -> ImportPlaylistScreen(
                        playback = playback,
                        onBack = goBack
                    )
                    is Screen.Collection -> CollectionScreen(
                        id = screen.id,
                        isAlbum = screen.isAlbum,
                        onBack = goBack,
                        onOpen = openTarget,
                        onPlay = onPlay
                    )
                    is Screen.Artist -> ArtistScreen(
                        id = screen.id,
                        onBack = goBack,
                        onOpen = openTarget,
                        onPlay = onPlay
                    )
                }
                }
            }
        }
        }
        // Glass: floating mini player and nav capsule draw over the scrolling content.
        if (isGlassRoot) {
            // Scrim: list content fades out before it reaches the bottom bars.
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(230.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Transparent,
                                MaterialTheme.colorScheme.background.copy(alpha = 0.92f),
                                MaterialTheme.colorScheme.background,
                                MaterialTheme.colorScheme.background
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (playbackState.current != null) {
                    Box(Modifier.fillMaxWidth().onSizeChanged { miniPlayerHeightPx = it.height }) {
                        MiniPlayer(playback, onExpand = { nowPlaying = true })
                    }
                }
                if (onTabRoot) {
                    Box(Modifier.fillMaxWidth().onSizeChanged { navBarHeightPx = it.height }) {
                        GlassNavBar(current = current, onSelect = goToTab)
                    }
                }
            }
        }
        MiniSheetHost(playback = playback)
        if (showRecognize) {
            RecognizeDialog(
                onDismiss = { showRecognize = false },
                onPlay = onPlay
            )
        }
        if (nowPlaying && playbackState.current != null) {
            NowPlayingScreen(
                playback = playback,
                accountVm = accountVm,
                onCollapse = { nowPlaying = false },
                onOpenArtist = { artistId ->
                    nowPlaying = false
                    backStack.add(Screen.Artist(artistId))
                }
            )
        }
        if (showPanda == true && companion != null && !VideoFullscreenState.active) {
            val onTab = current == Screen.Home || current == Screen.Search ||
                current == Screen.Library || current == Screen.Settings
            val searchDock = current == Screen.Search
            val bottomReserved = if (searchDock) {
                // Dock the cat on the mini player: only the nav bar sits under it.
                if (isGlassRoot) navBarHeightDp + 10.dp
                else (navBarHeightDp - navBottomInset).coerceAtLeast(0.dp) + 4.dp
            } else if (isGlassRoot) {
                (if (playbackState.current != null) 64.dp else 0.dp) +
                    (if (onTab) 62.dp else 0.dp) + 12.dp
            } else {
                (if (playbackState.current != null) 64.dp else 0.dp) +
                    (if (onTab) 84.dp else 0.dp) + 8.dp
            }
            PandaOverlay(
                playback = playback,
                nowPlaying = nowPlaying && playbackState.current != null,
                bottomReserved = bottomReserved,
                companion = companion.orEmpty().ifBlank { "panda" },
                sheetOpen = miniSheets.queueOpen,
                edgeOnly = detailPage,
                hidden = (detailPage && !DetailHeroVisibility.visible) ||
                    (searchDock && playbackState.current == null),
                edgeBandBottom = if (current is Screen.Collection) 200.dp else 110.dp,
                searchDock = searchDock
            )
        }
        val pendingUpdate = updateInfo
        val downloadState = updateDownloadState
        if (pendingUpdate != null) {
            val closeDialog: () -> Unit = {
                val keepDownload = downloadState is com.ytmrs.android.UpdateChecker.DownloadState.Downloading ||
                    downloadState is com.ytmrs.android.UpdateChecker.DownloadState.Ready
                updateInfo = null
                if (!keepDownload) com.ytmrs.android.UpdateChecker.resetDownload()
            }
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { closeDialog() },
                title = { Text("Update available") },
                text = {
                    Column {
                        Text(
                            "Version ${pendingUpdate.version} is available. You have ${com.ytmrs.android.BuildConfig.VERSION_NAME}."
                        )
                        if (pendingUpdate.releaseNotes.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "What's new",
                                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                fontSize = 13.sp
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                pendingUpdate.releaseNotes,
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .heightIn(max = 180.dp)
                                    .verticalScroll(androidx.compose.foundation.rememberScrollState())
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        when (downloadState) {
                            is com.ytmrs.android.UpdateChecker.DownloadState.Idle -> Text(
                                "Download now to update in place; your data is kept.",
                                fontSize = 13.sp
                            )
                            is com.ytmrs.android.UpdateChecker.DownloadState.Downloading -> {
                                val p = (downloadState as com.ytmrs.android.UpdateChecker.DownloadState.Downloading).progress
                                Text("Downloading update…")
                                Spacer(Modifier.height(8.dp))
                                if (p >= 0f) {
                                    androidx.compose.material3.LinearProgressIndicator(
                                        progress = { p },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Text("${(p * 100).toInt()}%", fontSize = 12.sp)
                                } else {
                                    androidx.compose.material3.LinearProgressIndicator(
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                            is com.ytmrs.android.UpdateChecker.DownloadState.Ready -> Text(
                                "Download complete. Install the update to finish.",
                                fontSize = 13.sp
                            )
                            is com.ytmrs.android.UpdateChecker.DownloadState.Error -> Text(
                                "Download failed: ${(downloadState as com.ytmrs.android.UpdateChecker.DownloadState.Error).message}",
                                fontSize = 13.sp
                            )
                        }
                    }
                },
                confirmButton = {
                    when (downloadState) {
                        is com.ytmrs.android.UpdateChecker.DownloadState.Idle ->
                            TextButton(onClick = {
                                com.ytmrs.android.UpdateChecker.startDownload(context, pendingUpdate)
                            }) { Text("Download") }
                        is com.ytmrs.android.UpdateChecker.DownloadState.Error ->
                            TextButton(onClick = {
                                com.ytmrs.android.UpdateChecker.startDownload(context, pendingUpdate)
                            }) { Text("Retry") }
                        is com.ytmrs.android.UpdateChecker.DownloadState.Ready ->
                            TextButton(onClick = {
                                val ready = downloadState as com.ytmrs.android.UpdateChecker.DownloadState.Ready
                                com.ytmrs.android.UpdateChecker.install(context, ready.file)
                            }) { Text("Install") }
                        else -> { }
                    }
                },
                dismissButton = {
                    TextButton(onClick = { closeDialog() }) {
                        Text(
                            when (downloadState) {
                                is com.ytmrs.android.UpdateChecker.DownloadState.Downloading -> "Hide"
                                is com.ytmrs.android.UpdateChecker.DownloadState.Ready -> "Close"
                                else -> "Later"
                            }
                        )
                    }
                }
            )
        }
    }
    }
}

private val NavSelected = Color.White
private val NavUnselected = Color(0xFFB3B3B3)

/** Spotify-style bottom bar: thick solid bar, five tabs with icon over label. */
@Composable
private fun SpotifyNavBar(current: Screen, onSelect: (Screen) -> Unit, onRecognize: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF0A0A0A))
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(86.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SpotifyNavItem("Home", current == Screen.Home, { onSelect(Screen.Home) }) { tint ->
                SpotifyHomeIcon(modifier = Modifier.size(26.dp), tint = tint)
            }
            SpotifyNavItem("Search", current == Screen.Search, { onSelect(Screen.Search) }) { tint ->
                Icon(Icons.Default.Search, contentDescription = "Search", tint = tint, modifier = Modifier.size(27.dp))
            }
            SpotifyNavItem("Your Library", current == Screen.Library, { onSelect(Screen.Library) }) { tint ->
                SpotifyLibraryIcon(modifier = Modifier.size(27.dp), tint = tint)
            }
            SpotifyNavItem("Settings", current == Screen.Settings, { onSelect(Screen.Settings) }) { tint ->
                Icon(Icons.Default.Settings, contentDescription = "Settings", tint = tint, modifier = Modifier.size(26.dp))
            }
            SpotifyNavItem("Recognize", false, onRecognize) { tint ->
                Icon(Icons.Rounded.Mic, contentDescription = "Recognize song", tint = tint, modifier = Modifier.size(27.dp))
            }
        }
    }
}

@Composable
private fun RowScope.SpotifyNavItem(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    icon: @Composable (Color) -> Unit
) {
    val tint = if (active) NavSelected else NavUnselected
    Column(
        modifier = Modifier
            .weight(1f)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        icon(tint)
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            color = tint,
            fontSize = 11.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false
        )
    }
}

/** Compact icon-only glass navigation capsule: selected icon sits in an accent circle. */
@Composable
private fun GlassNavBar(current: Screen, onSelect: (Screen) -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    val onAccent = MaterialTheme.colorScheme.onPrimary
    val shape = RoundedCornerShape(28.dp)
    val tabs = listOf(
        Triple(Screen.Home, null, "Home"),
        Triple(Screen.Search, Icons.Default.Search, "Search"),
        Triple(Screen.Library, Icons.Default.LibraryMusic, "Library"),
        Triple(Screen.Settings, Icons.Default.Settings, "Settings")
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .glassSurface(shape, strong = true, radius = 28.dp)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        tabs.forEach { (screen, icon, label) ->
            val selected = current == screen
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
                    .clip(CircleShape)
                    .clickable { onSelect(screen) },
                contentAlignment = Alignment.Center
            ) {
                if (selected) {
                    Box(
                        modifier = Modifier
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    listOf(
                                        accent.copy(alpha = 0.45f),
                                        Color.Transparent
                                    )
                                )
                            )
                    )
                }
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .then(
                            if (selected) Modifier
                                .background(accent)
                                .border(1.dp, Color.White.copy(alpha = 0.45f), CircleShape)
                            else Modifier
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    val iconTint = if (selected) onAccent else Color.White.copy(alpha = 0.86f)
                    if (icon == null) {
                        SpotifyHomeIcon(
                            modifier = Modifier.size(24.dp),
                            tint = iconTint
                        )
                    } else {
                        Icon(
                            imageVector = icon,
                            contentDescription = label,
                            tint = iconTint,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
        }
    }
}
