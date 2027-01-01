package com.ytmrs.android.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.ytmrs.android.BuildConfig
import com.ytmrs.android.HomeRegions
import com.ytmrs.android.UpdateChecker
import com.ytmrs.android.lyrics.LyricsBackdrop
import com.ytmrs.android.lyrics.LyricsCoordinator
import com.ytmrs.android.lyrics.LyricsProvider
import com.ytmrs.android.lyrics.LyricsStatus
import com.ytmrs.android.playback.AudioPrefs
import com.ytmrs.android.playback.AudioQuality
import com.ytmrs.android.playback.AutoplayPrefs
import com.ytmrs.android.jellyfin.JellyfinStore
import com.ytmrs.android.playback.PlaybackManager
import com.ytmrs.android.storage.AppStorage
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// Route names for the Settings pages.
private object SettingsRoute {
    const val MAIN = "settings_main"
    const val PLAYBACK = "settings_playback"
    const val LYRICS = "settings_lyrics"
    const val APPEARANCE = "settings_appearance"
    const val HOME_IMPORT = "settings_home_import"
    const val ABOUT = "settings_about"
    const val LYRICS_SOURCE = "settings_lyrics_source"
    const val IMPORT = "settings_import"
}

/** Settings tab: a flat list of pages, each opened with its own back arrow. */
@Composable
fun SettingsScreen(homeVm: HomeViewModel, onOpenJellyfin: () -> Unit = {}) {
    val nav = rememberNavController()
    NavHost(navController = nav, startDestination = SettingsRoute.MAIN) {
        composable(SettingsRoute.MAIN) {
            SettingsMain(
                homeVm = homeVm,
                onOpen = { route -> nav.navigate(route) },
                onOpenJellyfin = onOpenJellyfin
            )
        }
        composable(SettingsRoute.PLAYBACK) {
            PlaybackSettingsPage(onBack = { nav.popBackStack() })
        }
        composable(SettingsRoute.LYRICS) {
            LyricsSettingsPage(
                onBack = { nav.popBackStack() },
                onOpenSource = { nav.navigate(SettingsRoute.LYRICS_SOURCE) }
            )
        }
        composable(SettingsRoute.APPEARANCE) {
            AppearanceSettingsPage(onBack = { nav.popBackStack() })
        }
        composable(SettingsRoute.HOME_IMPORT) {
            HomeImportSettingsPage(
                homeVm = homeVm,
                onBack = { nav.popBackStack() },
                onOpenImport = { nav.navigate(SettingsRoute.IMPORT) }
            )
        }
        composable(SettingsRoute.ABOUT) {
            AboutSettingsPage(onBack = { nav.popBackStack() })
        }
        composable(SettingsRoute.LYRICS_SOURCE) {
            LyricsSourceSettingsPage(onBack = { nav.popBackStack() })
        }
        composable(SettingsRoute.IMPORT) {
            val context = LocalContext.current
            val playback = remember { PlaybackManager.get(context) }
            ImportPlaylistScreen(
                playback = playback,
                onBack = { nav.popBackStack() }
            )
        }
    }
}

// ------------------------------------------------------------------ main screen

@Composable
private fun SettingsMain(homeVm: HomeViewModel, onOpen: (String) -> Unit, onOpenJellyfin: () -> Unit) {
    val context = LocalContext.current
    val playback = remember { PlaybackManager.get(context) }
    val playbackState = playback.state
    var autoplayWindow by remember { mutableIntStateOf(AutoplayPrefs.window(context)) }
    var audioQuality by remember { mutableStateOf(AudioPrefs.get(context)) }
    val autoLock by LyricsCoordinator.autoLock.collectAsState()
    val translateOn by LyricsCoordinator.translateEnabled.collectAsState()
    val translateLang by LyricsCoordinator.translateLanguage.collectAsState()
    val fullBg by LyricsCoordinator.fullBackground.collectAsState()
    val backgroundAllowed = rememberBackgroundAllowed()
    var cacheBytes by remember { mutableLongStateOf(AppStorage.cacheBytes(context)) }
    var jellyfinOn by remember { mutableStateOf(JellyfinStore.isLoggedIn(context)) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                cacheBytes = AppStorage.cacheBytes(context)
                autoplayWindow = AutoplayPrefs.window(context)
                audioQuality = AudioPrefs.get(context)
                jellyfinOn = JellyfinStore.isLoggedIn(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val langLabel = LyricsCoordinator.TRANSLATION_LANGUAGES
        .firstOrNull { it.first == translateLang }?.second ?: translateLang

    SettingsMainContent(
        playbackSummary = buildString {
            append("Audio ")
            append(audioQuality.label)
            append(" · Background ")
            append(if (backgroundAllowed) "allowed" else "restricted")
            append(" · Autoplay ")
            append(if (playbackState.autoplay) "on" else "off")
            append(" · Skip last $autoplayWindow")
        },
        lyricsSummary = "Translation ${if (translateOn) "on ($langLabel)" else "off"} · " +
            "${fullBg.label} background · Lock screen ${if (autoLock) "on" else "off"}",
        appearanceSummary = "Colors and background",
        homeSummary = "Home region: ${homeVm.region.label} · Import playlists",
        jellyfinSummary = if (jellyfinOn) {
            "Signed in · ${JellyfinStore.serverUrl(context).ifBlank { "your server" }}"
        } else "Not signed in · Tap to connect your server",
        aboutSummary = "Version ${BuildConfig.VERSION_NAME} · Cache ${AppStorage.formatBytes(cacheBytes)}",
        onPlayback = { onOpen(SettingsRoute.PLAYBACK) },
        onLyrics = { onOpen(SettingsRoute.LYRICS) },
        onAppearance = { onOpen(SettingsRoute.APPEARANCE) },
        onHomeImport = { onOpen(SettingsRoute.HOME_IMPORT) },
        onJellyfin = onOpenJellyfin,
        onAbout = { onOpen(SettingsRoute.ABOUT) }
    )
}

@Composable
private fun SettingsMainContent(
    playbackSummary: String,
    lyricsSummary: String,
    appearanceSummary: String,
    homeSummary: String,
    jellyfinSummary: String,
    aboutSummary: String,
    onPlayback: () -> Unit,
    onLyrics: () -> Unit,
    onAppearance: () -> Unit,
    onHomeImport: () -> Unit,
    onJellyfin: () -> Unit,
    onAbout: () -> Unit
) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Text(
            text = "Settings",
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 30.sp,
            style = if (LocalThemeStyle.current == AppThemeStyle.GLASS) androidx.compose.ui.text.TextStyle(
                shadow = androidx.compose.ui.graphics.Shadow(
                    color = Color.Black.copy(alpha = 0.35f),
                    offset = androidx.compose.ui.geometry.Offset(0f, 2f),
                    blurRadius = 8f
                )
            ) else androidx.compose.ui.text.TextStyle.Default,
            modifier = Modifier.padding(start = 18.dp, end = 16.dp, top = 12.dp, bottom = 6.dp)
        )
        val glass = LocalThemeStyle.current == AppThemeStyle.GLASS
        if (glass) {
            // Subtle translucent group, no heavy borders or dividers.
            GlassCard(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(26.dp),
                radius = 26.dp
            ) {
                NavigationRow(
                    icon = Icons.Rounded.PlayCircle,
                    title = "Playback",
                    summary = playbackSummary,
                    onClick = onPlayback
                )
                NavigationRow(
                    icon = Icons.Rounded.Lyrics,
                    title = "Lyrics",
                    summary = lyricsSummary,
                    onClick = onLyrics
                )
                NavigationRow(
                    icon = Icons.Rounded.Palette,
                    title = "Appearance",
                    summary = appearanceSummary,
                    onClick = onAppearance
                )
                NavigationRow(
                    icon = Icons.Rounded.Home,
                    title = "Home and import",
                    summary = homeSummary,
                    onClick = onHomeImport
                )
                NavigationRow(
                    icon = Icons.Rounded.Cloud,
                    title = "Jellyfin",
                    summary = jellyfinSummary,
                    onClick = onJellyfin
                )
                NavigationRow(
                    icon = Icons.Rounded.Info,
                    title = "About",
                    summary = aboutSummary,
                    onClick = onAbout
                )
            }
        } else {
            Column(Modifier.fillMaxWidth()) {
                NavigationRow(
                    icon = Icons.Rounded.PlayCircle,
                    title = "Playback",
                    summary = playbackSummary,
                    onClick = onPlayback
                )
                RowDivider()
                NavigationRow(
                    icon = Icons.Rounded.Lyrics,
                    title = "Lyrics",
                    summary = lyricsSummary,
                    onClick = onLyrics
                )
                RowDivider()
                NavigationRow(
                    icon = Icons.Rounded.Palette,
                    title = "Appearance",
                    summary = appearanceSummary,
                    onClick = onAppearance
                )
                RowDivider()
                NavigationRow(
                    icon = Icons.Rounded.Home,
                    title = "Home and import",
                    summary = homeSummary,
                    onClick = onHomeImport
                )
                RowDivider()
                NavigationRow(
                    icon = Icons.Rounded.Cloud,
                    title = "Jellyfin",
                    summary = jellyfinSummary,
                    onClick = onJellyfin
                )
                RowDivider()
                NavigationRow(
                    icon = Icons.Rounded.Info,
                    title = "About",
                    summary = aboutSummary,
                    onClick = onAbout
                )
                RowDivider()
            }
        }
        Spacer(Modifier.height(LocalBottomInset.current + 24.dp))
    }
}

@Composable
private fun RowDivider() {
    androidx.compose.material3.HorizontalDivider(
        color = MaterialTheme.colorScheme.outlineVariant,
        modifier = Modifier.padding(horizontal = 16.dp)
    )
}

@Preview(showBackground = true, backgroundColor = 0xFF0E0E10)
@Composable
private fun SettingsMainPreview() {
    YtmTheme {
        SettingsMainContent(
            playbackSummary = "Background allowed · Autoplay on · Skip last 50",
            lyricsSummary = "Translation on (English) · Dynamic background · Lock screen on",
            appearanceSummary = "Dynamic background on",
            homeSummary = "Home region: Tamil Nadu · Import playlists",
            jellyfinSummary = "Not signed in · Tap to connect your server",
            aboutSummary = "Version ${BuildConfig.VERSION_NAME} · Cache 12.4 MB",
            onPlayback = {},
            onLyrics = {},
            onAppearance = {},
            onHomeImport = {},
            onJellyfin = {},
            onAbout = {}
        )
    }
}

// ------------------------------------------------------------------ playback page

@Composable
private fun PlaybackSettingsPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val playback = remember { PlaybackManager.get(context) }
    val state = playback.state
    val backgroundAllowed = rememberBackgroundAllowed()
    var showBatteryHelp by remember { mutableStateOf(false) }
    var showOemTips by remember { mutableStateOf(false) }
    var autoplayWindow by remember { mutableIntStateOf(AutoplayPrefs.window(context)) }
    var audioQuality by remember { mutableStateOf(AudioPrefs.get(context)) }
    var headphoneBoost by remember { mutableStateOf(AudioPrefs.headphoneBoost(context)) }
    var preloadOffline by remember { mutableStateOf(AudioPrefs.preloadEnabled(context)) }

    SettingsPage(title = "Playback", onBack = onBack) {
        SettingsGroup("Audio quality") {
            ValueRow(
                title = "Streaming quality",
                subtitle = audioQuality.summary,
                value = audioQuality.label,
                options = AudioQuality.entries.map {
                    SettingsOption(it.name, it.label, it.summary)
                },
                selectedValue = audioQuality.name,
                sheetTitle = "Audio quality",
                onSelect = { value ->
                    val picked = runCatching { AudioQuality.valueOf(value) }.getOrNull() ?: return@ValueRow
                    audioQuality = picked
                    AudioPrefs.set(context, picked)
                    playback.reapplyAudioQuality()
                }
            )
            SettingsHelper("Auto and Highest try the best direct stream first (Opus, or 256 kbps with YouTube Premium) and fall back to HLS if a network cuts it off.")
        }
        SettingsGroup("Preloading and offline") {
            SwitchRow(
                title = "Preload and cache songs",
                subtitle = "Saves the current song and the next two songs to the phone. They play without internet for a while and start faster.",
                checked = preloadOffline,
                onChange = { on ->
                    preloadOffline = on
                    AudioPrefs.setPreloadEnabled(context, on)
                    playback.onPreloadChanged()
                }
            )
            ActionRow(
                title = "Clear cached songs",
                onClick = {
                    com.ytmrs.android.playback.SongCache.clear(context)
                    android.widget.Toast.makeText(context, "Cached songs cleared", android.widget.Toast.LENGTH_SHORT).show()
                }
            )
            SettingsHelper("Up to ${com.ytmrs.android.storage.AppStorage.formatBytes(com.ytmrs.android.playback.SongCache.LIMIT_BYTES)} of songs are kept. The oldest songs are removed first.")
        }
        SettingsGroup("Headphones") {
            SwitchRow(
                title = "Optimise audio for headphones",
                subtitle = "Uses the highest audio bitrate while wired, USB or Bluetooth headphones are connected. Data saver keeps the low bitrate.",
                checked = headphoneBoost,
                onChange = { on ->
                    headphoneBoost = on
                    AudioPrefs.setHeadphoneBoost(context, on)
                    playback.refreshHeadphoneAudio()
                }
            )
            SettingsHelper(
                if (state.headphones.connected) {
                    "Connected: ${state.headphones.label()}"
                } else {
                    "No headphones connected. Plug in wired or USB headphones, or connect Bluetooth headphones."
                }
            )
            SettingsHelper("Bluetooth codec quality (AAC, LDAC, aptX) is set in Android Bluetooth settings and must be supported by your headphones.")
        }
        SettingsGroup("Background playback") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clickable {
                        if (backgroundAllowed) openAppSettings(context) else showBatteryHelp = true
                    }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Background playback",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        lineHeight = 20.sp
                    )
                    Text(
                        text = if (backgroundAllowed) {
                            "Allowed. Music keeps playing when the screen is off."
                        } else {
                            "Restricted. Tap to turn off battery limits."
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = if (backgroundAllowed) "Allowed" else "Restricted",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
            }
            ActionRow(
                title = "Battery tips for your phone",
                onClick = { showOemTips = true }
            )
        }
        SettingsGroup("Autoplay") {
            SwitchRow(
                title = "Autoplay similar songs",
                subtitle = "Adds similar songs to the queue when it nears the end.",
                checked = state.autoplay,
                onChange = { playback.toggleAutoplay() }
            )
            ValueRow(
                title = "Don't repeat songs from the last",
                value = "$autoplayWindow songs",
                options = listOf(10, 25, 50, 100).map {
                    SettingsOption(it.toString(), "$it songs")
                },
                selectedValue = autoplayWindow.toString(),
                enabled = state.autoplay,
                onSelect = { value ->
                    val count = value.toIntOrNull() ?: return@ValueRow
                    autoplayWindow = count
                    AutoplayPrefs.setWindow(context, count)
                }
            )
        }
    }

    if (showBatteryHelp) {
        AlertDialog(
            onDismissRequest = { showBatteryHelp = false },
            title = { Text("Keep music playing") },
            text = {
                Text("Allow this app to run without battery limits. Then music keeps playing when the screen is off or the app is closed.")
            },
            confirmButton = {
                TextButton(onClick = {
                    showBatteryHelp = false
                    requestIgnoreBattery(context)
                }) { Text("Open settings") }
            },
            dismissButton = {
                TextButton(onClick = { showBatteryHelp = false }) { Text("Not now") }
            }
        )
    }
    if (showOemTips) {
        BatteryTipsDialog(onClose = { showOemTips = false })
    }
}

@Composable
private fun BatteryTipsDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val tips = listOf(
        "Xiaomi, Redmi, POCO" to "Settings > Apps > Manage apps > ytm-android > Battery saver > No restrictions. Turn on Autostart too.",
        "Oppo, Realme, OnePlus" to "Settings > Battery > Background power consumption > ytm-android > Allow background activity. Allow Auto launch too.",
        "Vivo, iQOO" to "Settings > Battery > Background power management > ytm-android > Allow. Allow Autostart too.",
        "Samsung" to "Settings > Battery > Background usage limits > Never sleeping apps > Add ytm-android. Turn off Put unused apps to sleep.",
        "Other phones" to "Settings > Apps > ytm-android > Battery > Unrestricted."
    )
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Battery tips") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = "Each phone maker has its own battery settings. If music still stops, check the steps for your phone.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )
                for ((maker, step) in tips) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = maker,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = step,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onClose()
                openAppSettings(context)
            }) { Text("Open app settings") }
        },
        dismissButton = {
            TextButton(onClick = onClose) { Text("Close") }
        }
    )
}

// ------------------------------------------------------------------ lyrics page

@Composable
private fun LyricsSettingsPage(
    onBack: () -> Unit,
    onOpenSource: () -> Unit
) {
    val context = LocalContext.current
    val autoLock by LyricsCoordinator.autoLock.collectAsState()
    val translateOn by LyricsCoordinator.translateEnabled.collectAsState()
    val translateLang by LyricsCoordinator.translateLanguage.collectAsState()
    val fullBg by LyricsCoordinator.fullBackground.collectAsState()
    val lockBg by LyricsCoordinator.lockBackground.collectAsState()
    val offset by LyricsCoordinator.offsetMs.collectAsState()
    val lyricSources by LyricsCoordinator.sources.collectAsState()
    val lyricSourceIdx by LyricsCoordinator.selectedSource.collectAsState()
    val preferredSource by LyricsCoordinator.preferredSource.collectAsState()
    val lyricStatus by LyricsCoordinator.status.collectAsState()
    val translating by LyricsCoordinator.translating.collectAsState()

    val languageOptions = remember {
        LyricsCoordinator.TRANSLATION_LANGUAGES.map { (code, label) -> SettingsOption(code, label) }
    }
    val languageLabel = LyricsCoordinator.TRANSLATION_LANGUAGES
        .firstOrNull { it.first == translateLang }?.second ?: translateLang
    val backdropOptions = remember {
        LyricsBackdrop.values().map { SettingsOption(it.id, it.label) }
    }
    val currentSource = lyricSources.getOrNull(lyricSourceIdx)
    val sourceLabel = currentSource?.let { "${it.name} · ${it.syncLabel}" }
        ?: LyricsProvider.byKey(preferredSource ?: "")?.let { "${it.displayName} · ${it.syncLabel}" }
        ?: "Default order"
    var showOverlayHelp by remember { mutableStateOf(false) }

    if (showOverlayHelp) {
        AlertDialog(
            onDismissRequest = { showOverlayHelp = false },
            title = { Text("Allow overlay access") },
            text = {
                Column {
                    Text(
                        text = "Android blocks this permission for apps installed outside the Play Store. You need to allow restricted settings first.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "1. Tap Open app info.\n2. Tap the three-dot menu and choose Allow restricted settings.\n3. Open Display over other apps and turn it on.",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showOverlayHelp = false
                    openAppSettings(context)
                }) { Text("Open app info") }
            },
            dismissButton = {
                TextButton(onClick = { showOverlayHelp = false }) { Text("Close") }
            }
        )
    }

    SettingsPage(title = "Lyrics", onBack = onBack) {
        SettingsGroup("Display") {
            ValueRow(
                title = "Full-screen background",
                value = fullBg.label,
                options = backdropOptions,
                selectedValue = fullBg.id,
                onSelect = { id ->
                    LyricsBackdrop.from(id).let { LyricsCoordinator.setFullBackground(context, it) }
                }
            )
            SwitchRow(
                title = "Lock screen lyrics",
                subtitle = "Lyrics follow the song on the lock screen. Needs the overlay permission.",
                checked = autoLock,
                onChange = { on ->
                    LyricsCoordinator.setAutoLock(context, on)
                    if (on && !Settings.canDrawOverlays(context)) {
                        showOverlayHelp = true
                    }
                }
            )
            if (autoLock) {
                ValueRow(
                    title = "Lock screen background",
                    value = lockBg.label,
                    options = backdropOptions,
                    selectedValue = lockBg.id,
                    onSelect = { id ->
                        LyricsBackdrop.from(id).let { LyricsCoordinator.setLockBackground(context, it) }
                    }
                )
            }
            SettingsHelper("Dynamic moves the blurred album cover. Album cover shows the cover in full. Nothing keeps a plain dark background.")
        }
        SettingsGroup("Translation") {
            SwitchRow(
                title = "Translate lyrics",
                subtitle = "Translations that come with the lyrics always show.",
                checked = translateOn,
                onChange = { LyricsCoordinator.setTranslateEnabled(context, it) }
            )
            ValueRow(
                title = "Translate to",
                value = languageLabel,
                options = languageOptions,
                selectedValue = translateLang,
                searchable = true,
                sheetTitle = "Translate to",
                onSelect = { code -> LyricsCoordinator.setTranslateLanguage(context, code) }
            )
        }
        SettingsGroup("Sync and source") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Timing offset",
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 20.sp
                )
                Text(
                    text = when {
                        offset > 0 -> "+$offset ms"
                        else -> "$offset ms"
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
            }
            CenterSlider(
                value = offset.toFloat(),
                valueRange = -1500f..1500f,
                step = 50f,
                onValueChange = { raw ->
                    val snapped = (raw / 50f).roundToInt() * 50
                    LyricsCoordinator.setOffsetMs(context, snapped)
                },
                modifier = Modifier.padding(horizontal = 8.dp)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val buttonColors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurface
                )
                TextButton(
                    onClick = { LyricsCoordinator.setOffsetMs(context, offset - 50) },
                    colors = buttonColors
                ) { Text("-50 ms") }
                TextButton(
                    onClick = { LyricsCoordinator.setOffsetMs(context, offset + 50) },
                    colors = buttonColors
                ) { Text("+50 ms") }
                TextButton(
                    onClick = { LyricsCoordinator.setOffsetMs(context, 0) },
                    colors = buttonColors
                ) { Text("Reset") }
            }
            SettingsHelper("Move the slider right to show lyrics later. Move it left to show them earlier.")
            NavigationRow(
                icon = Icons.Rounded.Lyrics,
                title = "Lyrics source",
                summary = sourceLabel,
                onClick = onOpenSource
            )
            SettingsHelper("Pick a preferred source. Your choice for each song is remembered.")
        }
        if (translating) {
            SettingsHelper("Translating lyrics…")
        }
        if (lyricStatus == LyricsStatus.LOADING && lyricSources.isEmpty()) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Searching lyrics…",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp
                )
            }
        }
    }
}

// ------------------------------------------------------------------ lyrics source page

@Composable
private fun LyricsSourceSettingsPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val lyricSources by LyricsCoordinator.sources.collectAsState()
    val lyricSourceIdx by LyricsCoordinator.selectedSource.collectAsState()
    val preferredSource by LyricsCoordinator.preferredSource.collectAsState()
    val currentKey = lyricSources.getOrNull(lyricSourceIdx)?.id ?: preferredSource ?: ""

    SettingsPage(title = "Lyrics source", onBack = onBack) {
        SettingsHelper("Pick a preferred source. Your choice for each song is remembered.")
        Column(Modifier.fillMaxWidth()) {
            for (provider in LyricsProvider.values()) {
                val selected = provider.key == currentKey
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { LyricsCoordinator.setPreferredSource(context, provider.key) }
                        .padding(horizontal = 12.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = selected,
                        onClick = { LyricsCoordinator.setPreferredSource(context, provider.key) },
                        colors = RadioButtonDefaults.colors(
                            selectedColor = MaterialTheme.colorScheme.primary,
                            unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = provider.displayName,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 15.sp,
                            lineHeight = 19.sp
                        )
                        Text(
                            text = provider.syncLabel,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp,
                            lineHeight = 16.sp
                        )
                    }
                }
                RowDivider()
            }
        }
        if (lyricSources.isEmpty()) {
            SettingsHelper("Play a song to pick its source. Your pick is saved for that song.")
        }
    }
}

// ------------------------------------------------------------------ appearance page

@Composable
private fun AppearanceSettingsPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var dynamicOn by remember { mutableStateOf(DynamicBackgroundPrefs.enabled(context)) }
    val showPanda by com.ytmrs.android.PandaPrefs.showFlow(context).collectAsState(initial = true)
    val companion by com.ytmrs.android.PandaPrefs.companionFlow(context).collectAsState(initial = "panda")
    val catColor by com.ytmrs.android.PandaPrefs.catColorFlow(context).collectAsState(initial = "orange")
    val style by ThemePrefs.styleFlow(context).collectAsState(initial = AppThemeStyle.CLASSIC)
    val reduceTransparency by ThemePrefs.reduceTransparencyFlow(context).collectAsState(initial = false)
    val themeColor by ThemePrefs.themeColorFlow(context).collectAsState(initial = null)
    SettingsPage(title = "Appearance", onBack = onBack) {
        SettingsGroup("Look") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AppThemeStyle.entries.forEach { option ->
                    ThemePreviewCard(
                        style = option,
                        selected = style == option,
                        onClick = { scope.launch { ThemePrefs.setStyle(context, option) } },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            if (style == AppThemeStyle.GLASS) {
                SwitchRow(
                    title = "Reduce transparency",
                    subtitle = "Use solid surfaces instead of blur.",
                    checked = reduceTransparency,
                    onChange = { on ->
                        scope.launch { ThemePrefs.setReduceTransparency(context, on) }
                    }
                )
            }
            if (style == AppThemeStyle.GLASS) {
                ThemeColorRow(
                    selectedColor = themeColor,
                    onSelectAlbum = {
                        scope.launch {
                            ThemePrefs.setThemeColor(context, null)
                            ThemePrefs.setMatchColors(context, true)
                        }
                    },
                    onSelectColor = { argb ->
                        scope.launch { ThemePrefs.setThemeColor(context, argb) }
                    }
                )
            }
        }
        SettingsGroup("Background") {
            SwitchRow(
                title = "Dynamic background",
                subtitle = "Blurred, slowly moving album cover behind the app.",
                checked = dynamicOn,
                onChange = {
                    dynamicOn = it
                    DynamicBackgroundPrefs.set(context, it)
                }
            )
        }
        SettingsGroup("Companion") {
            ValueRow(
                title = "Companion",
                subtitle = "Pick the helper shown on screen.",
                value = when (companion) {
                    "prax" -> "Prax"
                    "cat" -> "Cat"
                    else -> "Panda"
                },
                options = listOf(
                    SettingsOption("panda", "Panda"),
                    SettingsOption("cat", "Cat"),
                    SettingsOption("prax", "Prax")
                ),
                selectedValue = companion,
                onSelect = { value ->
                    scope.launch { com.ytmrs.android.PandaPrefs.setCompanion(context, value) }
                }
            )
            if (companion == "cat") {
                ValueRow(
                    title = "Cat colour",
                    subtitle = "Pick the orange cat or the black cat.",
                    value = if (catColor == "black") "Black" else "Orange",
                    options = listOf(
                        SettingsOption("orange", "Orange cat"),
                        SettingsOption("black", "Black cat")
                    ),
                    selectedValue = catColor,
                    onSelect = { value ->
                        scope.launch { com.ytmrs.android.PandaPrefs.setCatColor(context, value) }
                    }
                )
            }
            SwitchRow(
                title = "Show companion",
                subtitle = "Turn the companion off to hide it fully.",
                checked = showPanda,
                onChange = { on ->
                    scope.launch { com.ytmrs.android.PandaPrefs.setShow(context, on) }
                }
            )
        }
    }
}

// ------------------------------------------------------------------ home and import page

@Composable
private fun HomeImportSettingsPage(
    homeVm: HomeViewModel,
    onBack: () -> Unit,
    onOpenImport: () -> Unit
) {
    val regionOptions = remember {
        HomeRegions.REGIONS.map { SettingsOption(it.id, it.label) }
    }
    SettingsPage(title = "Home and import", onBack = onBack) {
        SettingsGroup("Home") {
            ValueRow(
                title = "Home region",
                value = homeVm.region.label,
                subtitle = "The Home tab shows songs from this region.",
                options = regionOptions,
                selectedValue = homeVm.region.id,
                onSelect = { id ->
                    HomeRegions.REGIONS.firstOrNull { it.id == id }?.let { homeVm.selectRegion(it) }
                }
            )
        }
        SettingsGroup("Import") {
            ActionRow(
                title = "Import playlist",
                subtitle = "Spotify link, CSV file or a pasted list.",
                onClick = onOpenImport
            )
        }
    }
}

// ------------------------------------------------------------------ about page

private sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data object UpToDate : UpdateUiState
    data class Available(val info: UpdateChecker.UpdateInfo) : UpdateUiState
    data class Error(val message: String) : UpdateUiState
}

@Composable
private fun AboutSettingsPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var updateState by remember { mutableStateOf<UpdateUiState>(UpdateUiState.Idle) }
    val downloadState by UpdateChecker.downloadState.collectAsState()
    var cacheBytes by remember { mutableLongStateOf(AppStorage.cacheBytes(context)) }

    fun checkUpdates() {
        if (updateState is UpdateUiState.Checking) return
        updateState = UpdateUiState.Checking
        scope.launch {
            updateState = when (val result = UpdateChecker.checkStatus()) {
                is UpdateChecker.CheckStatus.UpToDate -> UpdateUiState.UpToDate
                is UpdateChecker.CheckStatus.Available -> UpdateUiState.Available(result.info)
                is UpdateChecker.CheckStatus.Error -> UpdateUiState.Error(result.message)
            }
        }
    }

    LaunchedEffect(downloadState) {
        val ready = downloadState as? UpdateChecker.DownloadState.Ready
        if (ready != null) UpdateChecker.install(context, ready.file)
    }

    SettingsPage(title = "About", onBack = onBack) {
        SettingsGroup("About") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Version",
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 20.sp
                )
                Text(
                    text = BuildConfig.VERSION_NAME,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 14.sp
                )
            }
        }
        SettingsGroup("Updates") {
            when (val state = updateState) {
                UpdateUiState.Idle -> ActionRow(
                    title = "Check for updates",
                    subtitle = "Checks GitHub for a newer version.",
                    onClick = { checkUpdates() }
                )
                UpdateUiState.Checking -> Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "Checking for updates…",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 14.sp
                    )
                }
                UpdateUiState.UpToDate -> {
                    SettingsHelper("You are up to date. Version ${BuildConfig.VERSION_NAME} is the latest.")
                    ActionRow(title = "Check again", onClick = { checkUpdates() })
                }
                is UpdateUiState.Available -> {
                    val info = state.info
                    SettingsHelper("Version ${info.version} is available. You have ${BuildConfig.VERSION_NAME}.")
                    if (info.releaseNotes.isNotBlank()) {
                        Text(
                            text = info.releaseNotes,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }
                    when (val dl = downloadState) {
                        is UpdateChecker.DownloadState.Idle -> ActionRow(
                            title = "Download update",
                            subtitle = "Installs in place. Your data is kept.",
                            onClick = { UpdateChecker.startDownload(context, info) }
                        )
                        is UpdateChecker.DownloadState.Downloading -> Column(
                            Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = if (dl.progress >= 0f) "Downloading update… ${(dl.progress * 100).toInt()}%"
                                else "Downloading update…",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 13.sp
                            )
                            if (dl.progress >= 0f) {
                                Spacer(Modifier.height(6.dp))
                                LinearProgressIndicator(
                                    progress = { dl.progress },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                Spacer(Modifier.height(6.dp))
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                        }
                        is UpdateChecker.DownloadState.Ready -> {
                            SettingsHelper("Download complete. Install the update to finish.")
                            ActionRow(
                                title = "Install update",
                                subtitle = "Opens the system installer. Your data is kept.",
                                onClick = { UpdateChecker.install(context, dl.file) }
                            )
                        }
                        is UpdateChecker.DownloadState.Error -> {
                            SettingsHelper("Download failed: ${dl.message}")
                            ActionRow(title = "Retry download", onClick = { UpdateChecker.startDownload(context, info) })
                        }
                    }
                    ActionRow(title = "Check again", onClick = {
                        UpdateChecker.resetDownload()
                        checkUpdates()
                    })
                }
                is UpdateUiState.Error -> {
                    SettingsHelper("Could not check for updates: ${state.message}")
                    ActionRow(title = "Try again", onClick = { checkUpdates() })
                }
            }
        }
        SettingsGroup("Storage") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Cache used",
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 20.sp
                )
                Text(
                    text = "${AppStorage.formatBytes(cacheBytes)} of ${AppStorage.limitLabel()}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 14.sp
                )
            }
            SettingsHelper("Cache and unwanted files delete automatically when they pass ${AppStorage.limitLabel()}. Old files go first.")
            ActionRow(
                title = "Clear cache now",
                subtitle = "Removes images, temporary files and saved lyrics cache.",
                onClick = {
                    AppStorage.clearCache(context)
                    cacheBytes = AppStorage.cacheBytes(context)
                }
            )
        }
    }
}

// ------------------------------------------------------------------ background permission

@Composable
private fun rememberBackgroundAllowed(): Boolean {
    val context = LocalContext.current
    val pm = remember(context) {
        context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    }
    var allowed by remember {
        mutableStateOf(pm?.isIgnoringBatteryOptimizations(context.packageName) == true)
    }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                allowed = pm?.isIgnoringBatteryOptimizations(context.packageName) == true
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return allowed
}

private fun requestIgnoreBattery(context: Context) {
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    if (pm?.isIgnoringBatteryOptimizations(context.packageName) == true) {
        openAppSettings(context)
        return
    }
    val direct = Intent(
        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
        Uri.parse("package:${context.packageName}")
    )
    val opened = runCatching { context.startActivity(direct) }.isSuccess
    if (!opened) openAppSettings(context)
}

private fun openAppSettings(context: Context) {
    val details = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.parse("package:${context.packageName}")
    )
    if (runCatching { context.startActivity(details) }.isFailure) {
        runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }
}
