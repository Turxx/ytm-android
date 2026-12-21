package com.ytmrs.android.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ytmrs.android.HomeRegions
import com.ytmrs.android.jam.JamManager
import com.ytmrs.android.playback.AutoplayPrefs
import com.ytmrs.android.playback.PlaybackManager
import com.ytmrs.android.lyrics.LockLyricsActivity
import com.ytmrs.android.UpdateChecker
import kotlinx.coroutines.launch
import com.ytmrs.android.lyrics.LyricsBackdrop
import com.ytmrs.android.lyrics.LyricsCoordinator
import com.ytmrs.android.lyrics.LyricsStatus
import kotlin.math.roundToInt

/**
 * The Settings tab. Holds all lyrics options (translation, backgrounds, sync
 * offset, source picker), the dynamic background switch, lock screen lyrics,
 * Home region and Listen Together.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(homeVm: HomeViewModel) {
    val context = LocalContext.current
    var dynamicOn by remember { mutableStateOf(DynamicBackgroundPrefs.enabled(context)) }
    val autoLock by LyricsCoordinator.autoLock.collectAsState()
    val translateOn by LyricsCoordinator.translateEnabled.collectAsState()
    val translateLang by LyricsCoordinator.translateLanguage.collectAsState()
    val fullBg by LyricsCoordinator.fullBackground.collectAsState()
    val lockBg by LyricsCoordinator.lockBackground.collectAsState()
    val offset by LyricsCoordinator.offsetMs.collectAsState()
    val lyricSources by LyricsCoordinator.sources.collectAsState()
    val lyricSourceIdx by LyricsCoordinator.selectedSource.collectAsState()
    val lyricStatus by LyricsCoordinator.status.collectAsState()
    val translating by LyricsCoordinator.translating.collectAsState()
    val jam by JamManager.state.collectAsState()
    var showJam by remember { mutableStateOf(false) }
    var showImport by remember { mutableStateOf(false) }
    var showBatteryHelp by remember { mutableStateOf(false) }
    var showOemTips by remember { mutableStateOf(false) }
    val playback = remember { PlaybackManager.get(context) }
    val playbackState = playback.state
    var autoplayWindow by remember { mutableIntStateOf(AutoplayPrefs.window(context)) }
    val scope = rememberCoroutineScope()
    var checkingUpdate by remember { mutableStateOf(false) }
    var updateInfo by remember { mutableStateOf<UpdateChecker.UpdateInfo?>(null) }
    var updateMessage by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = "Settings",
                color = MaterialTheme.colorScheme.onBackground,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 2.dp)
            )
        }

        // Home region.
        item {
            SettingsSection("HOME REGION") {
                Text(
                    text = "The Home tab shows songs from this region.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(0.dp)
                ) {
                    for (region in HomeRegions.REGIONS) {
                        FilterChip(
                            selected = homeVm.region.id == region.id,
                            onClick = { homeVm.selectRegion(region) },
                            label = { Text(region.label, fontSize = 12.sp) }
                        )
                    }
                }
            }
        }

        // Dynamic background.
        item {
            SettingsSection("APPEARANCE") {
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
        }

        // Lock screen lyrics.
        item {
            SettingsSection("LOCK SCREEN LYRICS") {
                SwitchRow(
                    title = "Show lyrics on the lock screen",
                    subtitle = "Lyrics follow the song on the lock screen. Needs the overlay permission.",
                    checked = autoLock,
                    onChange = { on ->
                        LyricsCoordinator.setAutoLock(context, on)
                        if (on && !Settings.canDrawOverlays(context)) {
                            runCatching {
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:${context.packageName}")
                                    )
                                )
                            }
                        }
                    }
                )
                Spacer(Modifier.height(6.dp))
                Button(
                    onClick = { LockLyricsActivity.start(context) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Open full-screen lyrics")
                }
            }
        }

        // Lyrics translation.
        item {
            SettingsSection("LYRICS TRANSLATION") {
                SwitchRow(
                    title = "Translate lyrics",
                    subtitle = "Shows a translation under each line. Shipped translations stay on.",
                    checked = translateOn,
                    onChange = { LyricsCoordinator.setTranslateEnabled(context, it) }
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Translate to",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(4.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(0.dp)
                ) {
                    for ((code, label) in LyricsCoordinator.TRANSLATION_LANGUAGES) {
                        FilterChip(
                            selected = translateLang == code,
                            onClick = { LyricsCoordinator.setTranslateLanguage(context, code) },
                            label = { Text(label, fontSize = 12.sp) }
                        )
                    }
                }
            }
        }

        // Lyrics backgrounds.
        item {
            SettingsSection("LYRICS BACKGROUND") {
                BackdropPicker(
                    title = "Full-screen lyrics",
                    selected = fullBg,
                    onSelect = { LyricsCoordinator.setFullBackground(context, it) }
                )
                Spacer(Modifier.height(10.dp))
                BackdropPicker(
                    title = "Lock screen lyrics",
                    selected = lockBg,
                    onSelect = { LyricsCoordinator.setLockBackground(context, it) }
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Dynamic moves the blurred album cover. Album cover shows the cover in full. Nothing keeps a plain dark background.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp
                )
            }
        }

        // Lyrics sync offset.
        item {
            SettingsSection("LYRICS SYNC") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Lyrics timing offset",
                        modifier = Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = when {
                            offset > 0 -> "+$offset ms"
                            else -> "$offset ms"
                        },
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Slider(
                    value = offset.toFloat(),
                    onValueChange = {
                        val snapped = (it / 50f).roundToInt() * 50
                        LyricsCoordinator.setOffsetMs(context, snapped)
                    },
                    valueRange = -1500f..1500f,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Move the slider right to show lyrics later. Move it left to show them earlier.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp
                )
            }
        }

        // Lyrics source for the current song.
        item {
            SettingsSection("LYRICS SOURCE") {
                Text(
                    text = "The app uses the ytm-rs source order and keeps your pick for each song.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp
                )
                Spacer(Modifier.height(6.dp))
                when {
                    lyricSources.isEmpty() && lyricStatus == LyricsStatus.LOADING -> Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.width(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Searching lyrics…",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 13.sp
                        )
                    }
                    lyricSources.isEmpty() -> Text(
                        text = "Play a song to choose its lyrics source.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp
                    )
                    else -> {
                        lyricSources.forEachIndexed { i, source ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { LyricsCoordinator.selectSource(i) }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = i == lyricSourceIdx,
                                    onClick = { LyricsCoordinator.selectSource(i) }
                                )
                                Spacer(Modifier.width(4.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = source.name,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = if (source.hasTranslation) {
                                            "${source.syncLabel} · with translation"
                                        } else {
                                            source.syncLabel
                                        },
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                        if (translating) {
                            Text(
                                text = "Translating lyrics…",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
        }

        // Background playback.
        item {
            SettingsSection("PLAYBACK") {
                Text(
                    text = "Android may stop music to save battery. Turn off battery limits so playback keeps going when the screen is off or the app is closed.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { showBatteryHelp = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Allow background playback")
                }
                Spacer(Modifier.height(6.dp))
                TextButton(
                    onClick = { showOemTips = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Battery tips for your phone")
                }
            }
        }

        // Autoplay.
        item {
            SettingsSection("AUTOPLAY") {
                SwitchRow(
                    title = "Autoplay similar songs",
                    subtitle = "Adds similar songs to the queue when it nears the end.",
                    checked = playbackState.autoplay,
                    onChange = { playback.toggleAutoplay() }
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Do not repeat songs from the last",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (count in listOf(10, 25, 50, 100)) {
                        FilterChip(
                            selected = autoplayWindow == count,
                            onClick = {
                                autoplayWindow = count
                                AutoplayPrefs.setWindow(context, count)
                            },
                            label = { Text("$count songs", fontSize = 12.sp) }
                        )
                    }
                }
            }
        }

        // Listen Together.
        item {
            SettingsSection("LISTEN TOGETHER") {
                Text(
                    text = if (jam.inRoom) {
                        if (jam.isHost) "You host room ${jam.code}." else "You joined room ${jam.code}."
                    } else {
                        "Listen to the same song with friends in a room."
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { showJam = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (jam.inRoom) "Room ${jam.code}" else "Open Listen Together")
                }
            }
        }

        // Spotify playlist import.
        item {
            SettingsSection("SPOTIFY IMPORT") {
                Text(
                    text = "Import a playlist from an Exportify CSV file or a pasted \"Artist - Title\" list. For a public Spotify playlist, paste its link in Library > Spotify. Songs are matched on YouTube Music.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { showImport = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Import a playlist")
                }
            }
        }

        // Updates.
        item {
            SettingsSection("UPDATES") {
                Text(
                    text = "Current version: ${com.ytmrs.android.BuildConfig.VERSION_NAME}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        UpdateChecker.resetDownload()
                        checkingUpdate = true
                        scope.launch {
                            val info = UpdateChecker.check()
                            checkingUpdate = false
                            if (info != null) {
                                updateInfo = info
                            } else {
                                updateMessage = "You are on the latest version."
                            }
                        }
                    },
                    enabled = !checkingUpdate,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (checkingUpdate) {
                        CircularProgressIndicator(
                            modifier = Modifier.width(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Checking…")
                    } else {
                        Text("Check for updates")
                    }
                }
            }
        }
    }

    if (showJam) {
        ListenTogetherDialog(onDismiss = { showJam = false })
    }

    if (showImport) {
        PlaylistImportDialog(playback = playback, onDismiss = { showImport = false })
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

    if (updateInfo != null) {
        val info = updateInfo!!
        val downloadState by UpdateChecker.downloadState.collectAsState()
        LaunchedEffect(downloadState) {
            val ready = downloadState as? UpdateChecker.DownloadState.Ready
            if (ready != null) {
                UpdateChecker.install(context, ready.file)
            }
        }
        AlertDialog(
            onDismissRequest = {
                if (downloadState !is UpdateChecker.DownloadState.Downloading) {
                    updateInfo = null
                    UpdateChecker.resetDownload()
                }
            },
            title = { Text("Update available") },
            text = {
                when (downloadState) {
                    is UpdateChecker.DownloadState.Idle -> Text(
                        "Version ${info.version} is available. You have ${com.ytmrs.android.BuildConfig.VERSION_NAME}. Download now to update in place; your data is kept."
                    )
                    is UpdateChecker.DownloadState.Downloading -> {
                        val p = (downloadState as UpdateChecker.DownloadState.Downloading).progress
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
                    is UpdateChecker.DownloadState.Ready -> Text("Download complete. Installing…")
                    is UpdateChecker.DownloadState.Error -> Text(
                        "Download failed: ${(downloadState as UpdateChecker.DownloadState.Error).message}"
                    )
                }
            },
            confirmButton = {
                when (downloadState) {
                    is UpdateChecker.DownloadState.Idle ->
                        TextButton(onClick = { UpdateChecker.startDownload(context, info) }) { Text("Download") }
                    is UpdateChecker.DownloadState.Error ->
                        TextButton(onClick = { UpdateChecker.startDownload(context, info) }) { Text("Retry") }
                    else -> { }
                }
            },
            dismissButton = {
                if (downloadState !is UpdateChecker.DownloadState.Downloading) {
                    TextButton(onClick = {
                        updateInfo = null
                        UpdateChecker.resetDownload()
                    }) { Text("Later") }
                }
            }
        )
    }
    if (updateMessage != null) {
        AlertDialog(
            onDismissRequest = { updateMessage = null },
            title = { Text("Updates") },
            text = { Text(updateMessage!!) },
            confirmButton = {
                TextButton(onClick = { updateMessage = null }) { Text("OK") }
            }
        )
    }

    if (showOemTips) {
        val tips = listOf(
            "Xiaomi, Redmi, POCO" to "Settings > Apps > Manage apps > ytm-android > Battery saver > No restrictions. Turn on Autostart too.",
            "Oppo, Realme, OnePlus" to "Settings > Battery > Background power consumption > ytm-android > Allow background activity. Allow Auto launch too.",
            "Vivo, iQOO" to "Settings > Battery > Background power management > ytm-android > Allow. Allow Autostart too.",
            "Samsung" to "Settings > Battery > Background usage limits > Never sleeping apps > Add ytm-android. Turn off Put unused apps to sleep.",
            "Other phones" to "Settings > Apps > ytm-android > Battery > Unrestricted."
        )
        AlertDialog(
            onDismissRequest = { showOemTips = false },
            title = { Text("Battery tips") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = "Each phone maker has its own battery settings. If music still stops, check the steps for your phone.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp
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
                            lineHeight = 17.sp
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showOemTips = false
                    openAppSettings(context)
                }) { Text("Open app settings") }
            },
            dismissButton = {
                TextButton(onClick = { showOemTips = false }) { Text("Close") }
            }
        )
    }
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BackdropPicker(
    title: String,
    selected: LyricsBackdrop,
    onSelect: (LyricsBackdrop) -> Unit
) {
    Text(
        text = title,
        color = MaterialTheme.colorScheme.onSurface,
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium
    )
    Spacer(Modifier.height(4.dp))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        for (backdrop in LyricsBackdrop.values()) {
            FilterChip(
                selected = selected == backdrop,
                onClick = { onSelect(backdrop) },
                label = { Text(backdrop.label, fontSize = 12.sp) }
            )
        }
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 2.dp
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = title,
                color = MaterialTheme.colorScheme.primary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp
            )
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp
            )
        }
        Spacer(Modifier.width(10.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
