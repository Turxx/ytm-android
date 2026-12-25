package com.ytmrs.android.playback

import android.content.Context
import com.ytmrs.android.BuildConfig
import com.ytmrs.android.CoreClient
import com.ytmrs.android.RecentStore
import com.ytmrs.android.TrackJson
import com.ytmrs.android.local.HistoryDb
import com.ytmrs.android.local.LocalLibrary
import com.ytmrs.core.SearchFilter
import com.ytmrs.core.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs

/** Autoplay settings: on/off and how many recent songs never repeat. */
object AutoplayPrefs {
    private const val PREFS = "ytm_autoplay"
    private const val ENABLED = "enabled"
    private const val WINDOW = "window"

    fun enabled(context: Context): Boolean = prefs(context).getBoolean(ENABLED, true)

    fun setEnabled(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(ENABLED, on).apply()
    }

    fun window(context: Context): Int = prefs(context).getInt(WINDOW, 50).coerceIn(5, 200)

    fun setWindow(context: Context, count: Int) {
        prefs(context).edit().putInt(WINDOW, count.coerceIn(5, 200)).apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/** Last.fm track.getSimilar. Works when LASTFM_API_KEY is set. */
object LastFmProvider {
    private const val API = "https://ws.audioscrobbler.com/2.0/"

    suspend fun related(track: Track): List<Track> {
        val key = BuildConfig.LASTFM_API_KEY
        if (key.isBlank()) return emptyList()
        val artist = track.artists.firstOrNull()?.name ?: return emptyList()
        val url = API + "?method=track.getsimilar" +
            "&artist=" + enc(artist) +
            "&track=" + enc(track.title) +
            "&limit=12&api_key=" + enc(key) + "&format=json"
        val body = withContext(Dispatchers.IO) { httpGet(url) } ?: return emptyList()
        val names = try {
            val arr = JSONObject(body).optJSONObject("similartracks")
                ?.optJSONArray("track") ?: return emptyList()
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val name = o.optString("name").trim()
                val by = o.optJSONObject("artist")?.optString("name")?.trim().orEmpty()
                if (name.isBlank()) null else (by to name)
            }
        } catch (_: Exception) {
            emptyList()
        }
        // Search the matches in parallel so suggestions arrive sooner.
        val found = coroutineScope {
            names.take(8).map { (by, name) ->
                async {
                    val q = listOf(by, name).filter { it.isNotBlank() }.joinToString(" ")
                    runCatching {
                        CoreClient.io { search(q, SearchFilter.SONGS) }.tracks.firstOrNull()
                    }.getOrNull()
                }
            }.awaitAll()
        }
        return found.filterNotNull().distinctBy { it.id }
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun httpGet(url: String): String? = runCatching {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 3000
            readTimeout = 4000
            setRequestProperty("User-Agent", "ytm-android")
        }
        try {
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()
}

/**
 * Builds a queue of songs that fit the current song. It mixes related
 * providers (Last.fm) with songs on the phone, listening history, YouTube
 * Music history, the same artist and the artists credited on the song. Each
 * candidate gets a score; picks are capped per artist so the queue stays
 * varied instead of looping one singer.
 */
object Autoplay {
    private val searchCache = mutableMapOf<String, List<Track>>()

    private data class Stats(
        val plays: Int = 0,
        val skips: Int = 0
    )

    suspend fun recommend(context: Context, current: Track, queue: List<Track>): List<Track> {
        val app = context.applicationContext
        val window = AutoplayPrefs.window(app)
        val exclude = mutableSetOf<String>()
        exclude += current.id
        exclude += queue.map { it.id }
        val recentIds = withContext(Dispatchers.IO) {
            runCatching { HistoryDb.get(app).dao().recentIds(window) }.getOrDefault(emptyList())
        }
        exclude += recentIds

        val candidates = LinkedHashMap<String, Track>()
        val bonus = HashMap<String, Double>()
        fun add(list: List<Track>, weight: Double) {
            for (t in list) {
                if (t.id.isBlank() || t.id in exclude) continue
                if (candidates.putIfAbsent(t.id, t) == null) bonus[t.id] = weight
                else if (weight > (bonus[t.id] ?: 0.0)) bonus[t.id] = weight
            }
        }

        // Last.fm similar songs come first: they fit the song best.
        add(runCatching { LastFmProvider.related(current) }.getOrDefault(emptyList()), 1.5)

        // Listening history: plays raise a song, skips lower it.
        val rows = withContext(Dispatchers.IO) {
            runCatching { HistoryDb.get(app).dao().recentRows(400) }.getOrDefault(emptyList())
        }
        val stats = HashMap<String, Stats>()
        val historyTracks = ArrayList<Track>()
        for (row in rows) {
            val track = runCatching {
                TrackJson.fromJson(JSONObject(row.trackJson))
            }.getOrNull() ?: continue
            val s = stats[track.id] ?: Stats()
            stats[track.id] = if (row.skipped) s.copy(skips = s.skips + 1) else s.copy(plays = s.plays + 1)
            historyTracks += track
        }
        add(historyTracks, 0.3)
        add(LocalLibrary.tracks.map { LocalLibrary.toTrack(it) }, 0.4)
        add(RecentStore.load(app), 0.2)
        if (CoreClient.ytm.signedIn()) {
            val hist = runCatching { CoreClient.io { history() } }.getOrNull()
            if (hist != null) add(hist, 0.6)
        }

        // Songs by the main artist and the other credited artists, in parallel.
        val artistNames = current.artists
            .map { it.name.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
            .take(3)
        if (artistNames.isNotEmpty()) {
            val searched = coroutineScope {
                artistNames.mapIndexed { index, name ->
                    async {
                        val key = name.lowercase()
                        val cached = searchCache[key]
                        val list = cached ?: runCatching {
                            CoreClient.io { search("$name songs", SearchFilter.SONGS) }.tracks.take(20)
                        }.getOrDefault(emptyList()).also { searchCache[key] = it }
                        index to list
                    }
                }.awaitAll()
            }
            for ((index, list) in searched) {
                add(list, if (index == 0) 0.8 else 1.0)
            }
        }

        if (candidates.isEmpty()) return emptyList()

        val currentArtists = current.artists.map { it.name.lowercase() }.filter { it.isNotBlank() }
        val mainArtist = currentArtists.firstOrNull().orEmpty()
        val currentAlbum = current.album?.name?.lowercase().orEmpty()
        val currentScript = scriptOf(current.title + " " + currentArtists.joinToString(" "))
        val currentSec = current.duration?.toLong() ?: 0L

        val scored = candidates.values.map { track ->
            var score = bonus[track.id] ?: 0.0
            val names = track.artists.map { it.name.lowercase() }
            val artistMatch = when {
                mainArtist.isNotBlank() && names.any { it == mainArtist } -> 6.0
                currentArtists.isNotEmpty() && names.any { it in currentArtists } -> 4.5
                mainArtist.isNotBlank() && names.any {
                    it.length > 2 && (it.contains(mainArtist) || mainArtist.contains(it))
                } -> 2.5
                else -> 0.0
            }
            score += artistMatch
            if (currentAlbum.isNotBlank() && track.album?.name?.lowercase() == currentAlbum) {
                score += 2.5
            }
            if (currentScript != 0 &&
                scriptOf(track.title + " " + track.artists.joinToString(" ") { it.name }) == currentScript
            ) {
                score += 2.0
            }
            val st = stats[track.id]
            if (st != null) {
                score += minOf(st.plays, 6) * 0.6
                score -= st.skips * 1.4
            }
            // Songs on the phone start at once, so they make good picks.
            if (LocalLibrary.isLocal(track.id)) score += 0.6
            val sec = track.duration?.toLong() ?: 0L
            if (currentSec in 60..900 && sec in 20..1800) {
                score -= (abs(sec - currentSec).toDouble() / 180.0).coerceAtMost(2.0)
            }
            // A small varied offset keeps the tail of the queue from repeating.
            score += ((track.id.hashCode() and 0x7fffffff) % 100) / 1000.0
            track to score
        }.sortedByDescending { it.second }

        // Pick with a cap of 2 songs per credited artist, then fill the rest if needed.
        val picks = ArrayList<Track>(10)
        val perArtist = HashMap<String, Int>()
        val leftover = ArrayList<Track>()
        fun artistKeys(t: Track): List<String> = t.artists
            .map { it.name.trim().lowercase() }
            .filter { it.isNotBlank() }
            .distinct()
        for ((track, _) in scored) {
            if (picks.size >= 10) break
            val keys = artistKeys(track)
            if (keys.any { (perArtist[it] ?: 0) >= 2 }) {
                leftover += track
                continue
            }
            picks += track
            keys.forEach { perArtist[it] = (perArtist[it] ?: 0) + 1 }
        }
        for (track in leftover) {
            if (picks.size >= 10) break
            picks += track
        }
        return picks.distinctBy { it.id }
    }

    /** Rough script group, for language matching: 1 Latin, 2 Devanagari, 3 Tamil, 4 other. */
    private fun scriptOf(text: String): Int {
        val code = text.firstOrNull { it.isLetter() }?.code ?: return 0
        return when {
            code in 0x0041..0x024F -> 1
            code in 0x0900..0x097F -> 2
            code in 0x0B80..0x0BFF -> 3
            code > 0x0250 -> 4
            else -> 0
        }
    }
}
