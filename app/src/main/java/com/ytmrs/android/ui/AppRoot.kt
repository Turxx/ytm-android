package com.ytmrs.android.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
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
    val dynamicWall = playbackState.current?.takeIf { !nowPlaying && DynamicBackgroundPrefs.enabled(context) }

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

    Box(Modifier.fillMaxSize()) {
        if (dynamicWall != null) {
            DynamicBackground(
                thumbs = dynamicWall.thumbs,
                playing = playbackState.playing,
                modifier = Modifier.fillMaxSize()
            )
        }
        Scaffold(
            containerColor = if (dynamicWall != null) Color.Transparent else MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHost) },
            bottomBar = {
                Column {
                    if (playbackState.current != null) {
                        MiniPlayer(playback, onExpand = { nowPlaying = true })
                    }
                    if (current == Screen.Home || current == Screen.Search || current == Screen.Library || current == Screen.Settings) {
                        NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                            val colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.surfaceVariant,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            val goTo: (Screen) -> Unit = { target ->
                                if (current != target) {
                                    backStack.clear()
                                    backStack.add(target)
                                }
                            }
                            NavigationBarItem(
                                selected = current == Screen.Home,
                                onClick = { goTo(Screen.Home) },
                                icon = { Icon(Icons.Default.Home, contentDescription = "Home") },
                                label = { Text("Home") },
                                colors = colors
                            )
                            NavigationBarItem(
                                selected = current == Screen.Search,
                                onClick = { goTo(Screen.Search) },
                                icon = { Icon(Icons.Default.Search, contentDescription = "Search") },
                                label = { Text("Search") },
                                colors = colors
                            )
                            NavigationBarItem(
                                selected = current == Screen.Library,
                                onClick = { goTo(Screen.Library) },
                                icon = { Icon(Icons.Default.LibraryMusic, contentDescription = "Library") },
                                label = { Text("Library") },
                                colors = colors
                            )
                            NavigationBarItem(
                                selected = current == Screen.Settings,
                                onClick = { goTo(Screen.Settings) },
                                icon = { Icon(Icons.Default.Settings, contentDescription = "Settings") },
                                label = { Text("Settings") },
                                colors = colors
                            )
                        }
                    }
                }
            }
        ) { padding ->
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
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
                        onOpenImport = { backStack.add(Screen.ImportPlaylist) }
                    )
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
            val bottomReserved = (if (playbackState.current != null) 64.dp else 0.dp) +
                (if (onTab) 84.dp else 0.dp) + 8.dp
            PandaOverlay(
                playback = playback,
                nowPlaying = nowPlaying && playbackState.current != null,
                bottomReserved = bottomReserved,
                companion = companion.orEmpty().ifBlank { "panda" }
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
