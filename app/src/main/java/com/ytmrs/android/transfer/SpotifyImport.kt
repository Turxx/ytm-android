package com.ytmrs.android.transfer

import android.content.Context
import com.ytmrs.android.CoreClient
import com.ytmrs.android.TrackJson
import com.ytmrs.core.SearchFilter
import com.ytmrs.core.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.TimeUnit

enum class MatchStatus(val label: String) {
    PENDING("Waiting"),
    MATCHED("Matched"),
    UNCERTAIN("Check this"),
    NOT_FOUND("Not found")
}

data class ImportEntry(
    val title: String,
    val artist: String,
    val durationMs: Long = 0L,
    val match: Track? = null,
    val status: MatchStatus = MatchStatus.PENDING
)

/** A public Spotify playlist read from its share link (no login). */
data class PublicSpotifyPlaylist(
    val name: String,
    val entries: List<ImportEntry>
)

/** One imported playlist stored on the phone. */
data class ImportedPlaylist(
    val name: String,
    val tracks: List<Track>,
    val createdAt: Long
)

/**
 * Spotify playlist import without Spotify audio. Reads an Exportify CSV file
 * or a pasted "Artist - Title" list and matches the songs on YouTube Music.
 */
object SpotifyImport {
    private const val BROWSER_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36"
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    /** The playlist id from a public Spotify playlist link or URI. */
    fun playlistId(link: String): String? {
        val trimmed = link.trim()
        if (trimmed.isEmpty()) return null
        Regex("spotify:playlist:([A-Za-z0-9]+)").find(trimmed)?.let { return it.groupValues[1] }
        Regex("open\\.spotify\\.com/(?:[A-Za-z-]+/)?playlist/([A-Za-z0-9]+)")
            .find(trimmed)?.let { return it.groupValues[1] }
        // A bare playlist id pasted on its own.
        if (Regex("^[A-Za-z0-9]{16,40}$").matches(trimmed)) return trimmed
        return null
    }

    /**
     * Read a public Spotify playlist from its embed page. No Spotify login is
     * needed. Private playlists and other links fail with a plain message.
     */
    suspend fun publicPlaylist(link: String): Result<PublicSpotifyPlaylist> =
        withContext(Dispatchers.IO) {
            runCatching {
                val id = playlistId(link) ?: error("Paste a public Spotify playlist link")
                val url = "https://open.spotify.com/embed/playlist/$id"
                val req = Request.Builder().url(url).header("User-Agent", BROWSER_UA).build()
                val html = http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        error("Only public Spotify playlists work. Check the link (HTTP ${resp.code})")
                    }
                    resp.body?.string().orEmpty()
                }
                val data = Regex(
                    "<script[^>]*id=\"__NEXT_DATA__\"[^>]*>(.*?)</script>",
                    RegexOption.DOT_MATCHES_ALL
                ).find(html)?.groupValues?.get(1)
                    ?: error("Only public Spotify playlists work. Check the link.")
                val entity = runCatching {
                    JSONObject(data).optJSONObject("props")?.optJSONObject("pageProps")
                        ?.optJSONObject("state")?.optJSONObject("data")?.optJSONObject("entity")
                }.getOrNull() ?: error("Only public Spotify playlists work. Check the link.")
                val title = entity.optString("name").ifBlank { entity.optString("title") }
                    .ifBlank { "Spotify playlist" }
                val list = entity.optJSONArray("trackList")
                    ?: error("This playlist has no songs, or it is private.")
                val entries = mutableListOf<ImportEntry>()
                for (i in 0 until list.length()) {
                    val t = list.optJSONObject(i) ?: continue
                    val song = t.optString("title").trim()
                    if (song.isBlank()) continue
                    val artist = t.optString("subtitle").trim()
                    entries.add(ImportEntry(song, artist, t.optLong("duration", 0L)))
                }
                if (entries.isEmpty()) error("No songs found in this playlist.")
                PublicSpotifyPlaylist(title, entries)
            }
        }

    fun parse(text: String): List<ImportEntry> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return emptyList()
        val first = trimmed.lineSequence().firstOrNull().orEmpty().lowercase(Locale.ROOT)
        return if (first.contains("track name") || first.contains("track uri")) {
            parseCsv(trimmed)
        } else {
            parseLines(trimmed)
        }
    }

    fun parseLines(text: String): List<ImportEntry> {
        val out = mutableListOf<ImportEntry>()
        for (raw in text.lines()) {
            var line = raw.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#")) continue
            // Drop a leading track number like "12. " or "12) ".
            line = line.replace(Regex("^\\d{1,4}[.)]\\s+"), "")
            val sep = listOf(" - ", " – ", " — ", "\t").map { line.indexOf(it) }.filter { it > 0 }.minOrNull()
            if (sep == null) {
                out.add(ImportEntry(title = line, artist = ""))
            } else {
                val left = line.substring(0, sep).trim()
                val right = line.substring(sep).trimStart('-', '–', '—', '\t', ' ').trim()
                if (left.isNotEmpty() && right.isNotEmpty()) {
                    out.add(ImportEntry(title = right, artist = left))
                }
            }
        }
        return out.distinctBy { norm(it.title) + "|" + norm(it.artist) }
    }

    fun parseCsv(text: String): List<ImportEntry> {
        val rows = csvRows(text)
        if (rows.isEmpty()) return emptyList()
        val header = rows.first().map { it.trim().lowercase(Locale.ROOT) }
        fun col(vararg names: String): Int =
            header.indexOfFirst { h -> names.any { h == it || h.contains(it) } }
        val titleCol = col("track name", "title", "name").takeIf { it >= 0 } ?: 0
        val artistCol = col("artist name(s)", "artist name", "artists", "artist").takeIf { it >= 0 } ?: 1
        val durCol = col("duration (ms)", "duration_ms", "duration (min)", "duration")
        val msHeader = durCol >= 0 && (header[durCol].contains("ms"))
        val out = mutableListOf<ImportEntry>()
        for (row in rows.drop(1)) {
            val title = row.getOrNull(titleCol)?.trim().orEmpty()
            if (title.isEmpty()) continue
            val artist = row.getOrNull(artistCol)?.trim().orEmpty()
            val rawDur = if (durCol >= 0) row.getOrNull(durCol)?.trim().orEmpty() else ""
            out.add(ImportEntry(title = title, artist = artist, durationMs = parseDuration(rawDur, msHeader)))
        }
        return out.distinctBy { norm(it.title) + "|" + norm(it.artist) }
    }

    private fun parseDuration(raw: String, headerIsMs: Boolean): Long {
        if (raw.isBlank()) return 0L
        val colon = raw.split(":")
        if (colon.size >= 2) {
            val parts = colon.mapNotNull { it.trim().toLongOrNull() }
            if (parts.size == colon.size) {
                return when (parts.size) {
                    2 -> (parts[0] * 60 + parts[1]) * 1000L
                    3 -> (parts[0] * 3600 + parts[1] * 60 + parts[2]) * 1000L
                    else -> 0L
                }
            }
        }
        val num = raw.toDoubleOrNull() ?: return 0L
        return when {
            headerIsMs -> num.toLong()
            num > 1000 -> num.toLong() // most likely milliseconds
            else -> (num * 1000).toLong() // seconds
        }
    }

    private fun csvRows(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                inQuotes && c == '"' -> {
                    if (i + 1 < text.length && text[i + 1] == '"') {
                        field.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                }
                c == '"' && field.isEmpty() && !inQuotes -> inQuotes = true
                c == ',' && !inQuotes -> {
                    row.add(field.toString())
                    field.clear()
                }
                (c == '\n' || c == '\r') && !inQuotes -> {
                    if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                    row.add(field.toString())
                    field.clear()
                    if (row.any { it.isNotBlank() }) rows.add(row)
                    row = mutableListOf()
                }
                else -> field.append(c)
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) {
            row.add(field.toString())
            if (row.any { it.isNotBlank() }) rows.add(row)
        }
        return rows
    }

    /** Lowercase, no accents, no brackets or extra words. */
    fun norm(value: String): String {
        val base = Normalizer.normalize(value, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase(Locale.ROOT)
            .replace(Regex("\\([^)]*\\)|\\[[^\\]]*\\]"), " ")
            .replace(Regex("\\b(feat|ft|featuring|remaster|remastered|from|official|video|audio|lyrics?|version)\\b"), " ")
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
        return base.replace(Regex("\\s+"), " ")
    }

    private fun words(value: String): Set<String> =
        norm(value).split(' ').filter { it.isNotBlank() }.toSet()

    private fun titleScore(a: String, b: String): Double {
        val x = words(a)
        val y = words(b)
        if (x.isEmpty() || y.isEmpty()) return 0.0
        return x.intersect(y).size.toDouble() / maxOf(x.size, y.size).toDouble()
    }

    private fun artistScore(entryArtist: String, track: Track): Double {
        val want = words(entryArtist)
        if (want.isEmpty()) return 0.5
        val have = words(track.artists.joinToString(" ") { it.name })
        if (have.isEmpty()) return 0.0
        return want.count { it in have }.toDouble() / want.size.toDouble()
    }

    /** Find the best YouTube Music song for each entry. */
    suspend fun match(entries: List<ImportEntry>, onProgress: (Int, Int) -> Unit): List<ImportEntry> {
        val out = mutableListOf<ImportEntry>()
        entries.forEachIndexed { i, entry ->
            val query = listOf(entry.title, entry.artist).filter { it.isNotBlank() }.joinToString(" ")
            val tracks = runCatching {
                CoreClient.io { search(query, SearchFilter.SONGS) }.tracks
            }.getOrDefault(emptyList())
            var best: Track? = null
            var bestScore = 0.0
            for (t in tracks.take(8)) {
                val ts = titleScore(entry.title, t.title)
                val asScore = artistScore(entry.artist, t)
                var score = ts * 0.65 + asScore * 0.25
                val td = t.duration?.toLong()?.times(1000L) ?: 0L
                if (entry.durationMs > 0 && td > 0) {
                    val diff = kotlin.math.abs(entry.durationMs - td)
                    score += when {
                        diff <= 3000 -> 0.10
                        diff > 30_000 -> -0.10
                        else -> 0.0
                    }
                }
                if (score > bestScore) {
                    bestScore = score
                    best = t
                }
            }
            val status = when {
                best == null || bestScore < 0.45 -> MatchStatus.NOT_FOUND
                bestScore >= 0.78 && titleScore(entry.title, best.title) >= 0.70 -> MatchStatus.MATCHED
                else -> MatchStatus.UNCERTAIN
            }
            out.add(
                entry.copy(
                    match = if (status == MatchStatus.NOT_FOUND) null else best,
                    status = status
                )
            )
            onProgress(i + 1, entries.size)
        }
        return out
    }

    /** Search results for the manual fix step. */
    suspend fun searchCandidates(query: String): List<Track> =
        runCatching {
            CoreClient.io { search(query, SearchFilter.SONGS) }.tracks.take(12)
        }.getOrDefault(emptyList())
}

/** Imported playlists saved as JSON in app storage. */
object ImportedPlaylists {
    private const val FILE = "imported_playlists.json"
    private val _revision = MutableStateFlow(0L)
    /** Goes up on every change, so open Library pages reload the saved playlists. */
    val revision: StateFlow<Long> = _revision.asStateFlow()

    fun load(context: Context): List<ImportedPlaylist> {
        val file = File(context.applicationContext.filesDir, FILE)
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val tracks = TrackJson.listFromJson(o.optString("tracksJson", "[]"))
                ImportedPlaylist(
                    name = o.optString("name", "Imported playlist"),
                    tracks = tracks,
                    createdAt = o.optLong("createdAt", 0L)
                )
            }
        }.getOrDefault(emptyList())
    }

    fun add(context: Context, name: String, tracks: List<Track>): ImportedPlaylist {
        val item = ImportedPlaylist(name, tracks, System.currentTimeMillis())
        save(context, load(context) + item)
        return item
    }

    fun remove(context: Context, createdAt: Long) {
        save(context, load(context).filter { it.createdAt != createdAt })
    }

    /** Add one song to an existing playlist. Duplicate songs are ignored. */
    fun addTrack(context: Context, createdAt: Long, track: Track) {
        val list = load(context).map { p ->
            if (p.createdAt == createdAt) {
                if (p.tracks.any { it.id == track.id }) p else p.copy(tracks = p.tracks + track)
            } else p
        }
        save(context, list)
    }

    private fun save(context: Context, list: List<ImportedPlaylist>) {
        val arr = JSONArray()
        for (p in list) {
            arr.put(JSONObject().apply {
                put("name", p.name)
                put("createdAt", p.createdAt)
                put("tracksJson", TrackJson.listToJson(p.tracks))
            })
        }
        runCatching { File(context.applicationContext.filesDir, FILE).writeText(arr.toString()) }
        _revision.value = _revision.value + 1
    }
}
