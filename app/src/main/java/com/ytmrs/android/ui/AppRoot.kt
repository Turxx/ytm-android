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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
import com.ytmrs.android.SignInActivity
import com.ytmrs.android.SignInResult
import com.ytmrs.android.playback.PlaybackManager
import com.ytmrs.core.Target
import com.ytmrs.core.Track
import kotlinx.coroutines.launch

sealed interface Screen {
    data object Home : Screen
    data object Search : Screen
    data object Library : Screen
    data object Settings : Screen
    data object ImportPlaylist : Screen
    data class Collection(val id: String, val isAlbum: Boolean) : Screen
    data class Artist(val id: String) : Screen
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
        } else {
            accountVm.notice("Sign-in was closed. You are still signed out.")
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
            playback.play(tracks, index)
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
        updateInfo = com.ytmrs.android.UpdateChecker.check()
    }

    BackHandler(enabled = backStack.size > 1 && !nowPlaying, onBack = goBack)

    val dynamicWall = playbackState.current?.takeIf { DynamicBackgroundPrefs.enabled(context) }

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
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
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
                    is Screen.Settings -> SettingsScreen(homeVm)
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
        if (!nowPlaying) {
            FloatingPanda(playback = playback)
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
        val pendingUpdate = updateInfo
        val downloadState by com.ytmrs.android.UpdateChecker.downloadState.collectAsState()
        if (pendingUpdate != null) {
            // Auto-install once the download finishes.
            LaunchedEffect(downloadState) {
                val ready = downloadState as? com.ytmrs.android.UpdateChecker.DownloadState.Ready
                if (ready != null) {
                    com.ytmrs.android.UpdateChecker.install(context, ready.file)
                }
            }
            androidx.compose.material3.AlertDialog(
                onDismissRequest = {
                    if (downloadState !is com.ytmrs.android.UpdateChecker.DownloadState.Downloading) {
                        updateInfo = null
                        com.ytmrs.android.UpdateChecker.resetDownload()
                    }
                },
                title = { Text("Update available") },
                text = {
                    when (downloadState) {
                        is com.ytmrs.android.UpdateChecker.DownloadState.Idle -> Text(
                            "Version ${pendingUpdate.version} is available. You have ${com.ytmrs.android.BuildConfig.VERSION_NAME}. Download now to update in place; your data is kept."
                        )
                        is com.ytmrs.android.UpdateChecker.DownloadState.Downloading -> {
                            val p = (downloadState as com.ytmrs.android.UpdateChecker.DownloadState.Downloading).progress
                            Column {
                                Text("Downloading update…")
                                Spacer(Modifier.height(8.dp))
                                if (p >= 0f) {
                                    androidx.compose.material3.LinearProgressIndicator(
                                        progress = p,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Text("${(p * 100).toInt()}%", fontSize = 12.sp)
                                } else {
                                    androidx.compose.material3.CircularProgressIndicator()
                                }
                            }
                        }
                        is com.ytmrs.android.UpdateChecker.DownloadState.Ready -> Text("Download complete. Installing…")
                        is com.ytmrs.android.UpdateChecker.DownloadState.Error -> Text(
                            "Download failed: ${(downloadState as com.ytmrs.android.UpdateChecker.DownloadState.Error).message}"
                        )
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
                        else -> { }
                    }
                },
                dismissButton = {
                    if (downloadState !is com.ytmrs.android.UpdateChecker.DownloadState.Downloading) {
                        TextButton(onClick = {
                            updateInfo = null
                            com.ytmrs.android.UpdateChecker.resetDownload()
                        }) { Text("Later") }
                    }
                }
            )
        }
    }
}
