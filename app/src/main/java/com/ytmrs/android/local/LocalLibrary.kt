package com.ytmrs.android.local

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ytmrs.core.Link
import com.ytmrs.core.Thumb
import com.ytmrs.core.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Shared local music state. Local song ids start with "local:". */
object LocalLibrary {
    private const val PREFIX = "local:"
    private const val PREFS = "ytm_local"
    private const val TREES = "saf_trees"
    private const val FILES = "saf_files"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var tracks by mutableStateOf<List<LocalTrack>>(emptyList())
        private set
    var scanning by mutableStateOf(false)
        private set
    var progressText by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    fun isLocal(trackId: String): Boolean = trackId.startsWith(PREFIX)

    fun uriFor(context: Context, trackId: String): Uri? {
        if (!isLocal(trackId)) return null
        val key = trackId.removePrefix(PREFIX)
        val item = tracks.firstOrNull { it.key == key } ?: return null
        return runCatching { Uri.parse(item.uri) }.getOrNull()
    }

    fun toTrack(item: LocalTrack): Track {
        val thumbs = item.artPath?.let { path ->
            val file = File(path)
            if (file.exists()) listOf(Thumb(Uri.fromFile(file).toString(), 512u, 512u)) else emptyList()
        } ?: emptyList()
        return Track(
            id = PREFIX + item.key,
            title = item.title,
            artists = if (item.artist.isBlank()) emptyList() else listOf(Link(item.artist, null)),
            album = item.album.takeIf { it.isNotBlank() }?.let { Link(it, null) },
            duration = (item.durationMs / 1000).toUInt().takeIf { it > 0u },
            thumbs = thumbs,
            trackNr = item.trackNumber?.takeIf { it > 0 }?.toUInt(),
            plays = null,
            musicVideo = false,
            video = false,
            explicit = false
        )
    }

    /** Second line for a local song row, for example "Artist · AAC · 131 kbps". */
    fun detail(item: LocalTrack): String {
        val parts = buildList {
            if (item.artist.isNotBlank()) add(item.artist)
            if (item.codec.isNotBlank()) add(item.codec)
            if (item.bitrate > 0) add("${item.bitrate / 1000} kbps")
        }
        return parts.joinToString(" · ")
    }

    fun init(context: Context) {
        scope.launch { refresh(context) }
    }

    suspend fun refresh(context: Context) {
        val items = withContext(Dispatchers.IO) { LocalDb.get(context).tracks().all() }
        tracks = items
    }

    fun startScan(context: Context) {
        if (scanning) return
        val app = context.applicationContext
        scope.launch { LocalScanner.scan(app) }
    }

    fun remove(context: Context, item: LocalTrack) {
        val app = context.applicationContext
        scope.launch {
            withContext(Dispatchers.IO) { LocalDb.get(app).tracks().delete(item.key) }
            refresh(app)
        }
    }

    fun addTree(context: Context, uri: Uri) {
        val set = trees(context).toMutableSet()
        set.add(uri.toString())
        prefs(context).edit().putStringSet(TREES, set).apply()
    }

    fun trees(context: Context): Set<String> =
        prefs(context).getStringSet(TREES, emptySet())?.toSet() ?: emptySet()

    /** Single audio files imported with the system file picker. */
    fun addFiles(context: Context, uris: List<Uri>) {
        if (uris.isEmpty()) return
        val set = files(context).toMutableSet()
        uris.forEach { set.add(it.toString()) }
        prefs(context).edit().putStringSet(FILES, set).apply()
    }

    fun files(context: Context): Set<String> =
        prefs(context).getStringSet(FILES, emptySet())?.toSet() ?: emptySet()

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    internal fun beginScan() {
        scanning = true
        progressText = "Scanning…"
        message = null
    }

    internal fun setProgress(done: Int, total: Int) {
        progressText = if (total > 0) "Scanning $done / $total" else "Scanning…"
    }

    internal fun finishScan(result: String?) {
        scanning = false
        progressText = null
        message = result
    }
}
