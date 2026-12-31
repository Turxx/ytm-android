package com.ytmrs.android.ui

import android.app.Application
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ytmrs.android.downloads.DownloadManager
import com.ytmrs.android.downloads.DownloadedTrack
import com.ytmrs.android.local.LocalLibrary
import com.ytmrs.android.transfer.ImportedPlaylists
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * On-phone part of the Library: local songs, app downloads and saved
 * (Spotify-imported) playlists. Everything is exposed as one StateFlow.
 */
class LibraryCatalogViewModel(app: Application) : AndroidViewModel(app) {
    private val context = app.applicationContext
    private val local = MutableStateFlow(LocalLibrary.tracks)
    private val imported = MutableStateFlow<List<com.ytmrs.android.transfer.ImportedPlaylist>>(emptyList())
    private val downloads = DownloadManager.items
    private val bytes = MutableStateFlow(0L)

    private val initial = LibraryCatalog(
        local = LocalLibrary.tracks,
        downloads = DownloadManager.items.value,
        imported = emptyList(),
        downloadBytes = 0L
    )

    val catalog: StateFlow<LibraryCatalog> = combine(local, downloads, imported, bytes) { l, d, i, b ->
        LibraryCatalog(l, d, i, b)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, initial)

    init {
        DownloadManager.init(context)
        LocalLibrary.init(context)
        viewModelScope.launch {
            snapshotFlow { LocalLibrary.tracks }.collect { local.value = it }
        }
        viewModelScope.launch {
            // Reload saved playlists on start and after every add or remove.
            ImportedPlaylists.revision.collect {
                val saved = withContext(Dispatchers.IO) { ImportedPlaylists.load(context) }
                imported.value = saved
            }
        }
        viewModelScope.launch {
            downloads.collect { list ->
                bytes.value = withContext(Dispatchers.IO) { downloadBytes(list) }
            }
        }
    }

    /** Re-read saved playlists and local songs. Called when a library page resumes. */
    fun refresh() {
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) { ImportedPlaylists.load(context) }
            imported.value = saved
            runCatching { LocalLibrary.refresh(context) }
            local.value = LocalLibrary.tracks
        }
    }

    private fun downloadBytes(list: List<DownloadedTrack>): Long {
        val audio = list.sumOf { d ->
            val audioBytes = runCatching { File(d.file).length() }.getOrDefault(0L)
            val artBytes = d.art?.let { runCatching { File(it).length() }.getOrDefault(0L) } ?: 0L
            audioBytes + artBytes
        }
        val lyricsDir = File(File(context.filesDir, "downloads"), "lyrics")
        val lyrics = runCatching {
            lyricsDir.listFiles()?.sumOf { it.length() } ?: 0L
        }.getOrDefault(0L)
        return audio + lyrics
    }
}
