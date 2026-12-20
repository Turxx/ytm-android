package com.ytmrs.android.playback

import android.content.Context
import com.ytmrs.android.BuildConfig
import com.ytmrs.android.CoreClient
import com.ytmrs.android.RecentStore
import com.ytmrs.android.TrackJson
import com.ytmrs.android.local.HistoryDb
import com.ytmrs.android.local.HistoryStore
import com.ytmrs.android.local.LocalLibrary
import com.ytmrs.core.SearchFilter
import com.ytmrs.core.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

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

/** Finds songs that fit the current song. Add new sources behind this interface. */
interface RelatedTracksProvider {
    suspend fun related(context: Context, track: Track): List<Track>
}

/** Priority 1: the music source's own related/radio endpoint. ytm-core has none. */
object SourceRelatedProvider : RelatedTracksProvider {
    override suspend fun related(context: Context, track: Track): List<Track> = emptyList()
}

/** Priority 2: Last.fm track.getSimilar. Works when LASTFM_API_KEY is set. */
object LastFmProvider : RelatedTracksProvider {
    private const val API = "https://ws.audioscrobbler.com/2.0/"

    override suspend fun related(context: Context, track: Track): List<Track> {
        val key = BuildConfig.LASTFM_API_KEY
        if (key.isBlank()) return emptyList()
        val artist = track.artists.firstOrNull()?.name ?: return emptyList()
        val url = API + "?method=track.getsimilar" +
            "&artist=" + enc(artist) +
            "&track=" + enc(track.title) +
            "&limit=10&api_key=" + enc(key) + "&format=json"
        val body = httpGet(url) ?: return emptyList()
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
        val out = mutableListOf<Track>()
        for ((by, name) in names.take(5)) {
            val q = listOf(by, name).filter { it.isNotBlank() }.joinToString(" ")
            val found = runCatching {
                CoreClient.io { search(q, SearchFilter.SONGS) }.tracks.firstOrNull()
            }.getOrNull()
            if (found != null && out.none { it.id == found.id }) out += found
        }
        return out
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun httpGet(url: String): String? = runCatching {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 4000
            readTimeout = 5000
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

/** Builds a queue of similar songs from the source, Last.fm, then on-device data. */
object Autoplay {
    private val providers: List<RelatedTracksProvider> = listOf(
        SourceRelatedProvider,
        LastFmProvider
    )
    private val searchCache = mutableMapOf<String, List<Track>>()

    suspend fun recommend(context: Context, current: Track, queue: List<Track>): List<Track> {
        val app = context.applicationContext
        val window = AutoplayPrefs.window(app)
        val exclude = mutableSetOf<String>()
        exclude += current.id
        exclude += queue.map { it.id }
        exclude += withContext(Dispatchers.IO) {
            runCatching { HistoryDb.get(app).dao().recentIds(window) }.getOrDefault(emptyList())
        }

        for (provider in providers) {
            val found = runCatching { provider.related(app, current) }
                .getOrDefault(emptyList())
                .filter { it.id !in exclude }
                .distinctBy { it.id }
            if (found.isNotEmpty()) return found.take(10)
        }

        return onDevice(app, current, exclude)
    }

    private suspend fun onDevice(
        context: Context,
        current: Track,
        exclude: Set<String>
    ): List<Track> {
        val candidates = LinkedHashMap<String, Track>()
        fun addAll(list: List<Track>) {
            for (t in list) {
                if (t.id.isNotBlank() && t.id !in exclude) candidates.putIfAbsent(t.id, t)
            }
        }

        // Songs already on the phone.
        addAll(LocalLibrary.tracks.map { LocalLibrary.toTrack(it) })
        // Recent plays.
        addAll(RecentStore.load(context))

        // Listening history: plays raise a song, skips lower it.
        val rows = withContext(Dispatchers.IO) {
            runCatching { HistoryDb.get(context).dao().recentRows(400) }.getOrDefault(emptyList())
        }
        val plays = HashMap<String, Int>()
        val skips = HashMap<String, Int>()
        for (row in rows) {
            val track = runCatching {
                TrackJson.fromJson(JSONObject(row.trackJson))
            }.getOrNull() ?: continue
            if (track.id in exclude) continue
            candidates.putIfAbsent(track.id, track)
            plays[track.id] = (plays[track.id] ?: 0) + 1
            if (row.skipped) skips[track.id] = (skips[track.id] ?: 0) + 1
        }

        // YouTube Music history, when signed in.
        if (CoreClient.ytm.signedIn()) {
            val hist = runCatching { CoreClient.io { history() } }.getOrNull()
            if (hist != null) addAll(hist)
        }

        // More songs by the main artist (cached for this session).
        val mainArtist = current.artists.firstOrNull { it.name.isNotBlank() }?.name
        if (!mainArtist.isNullOrBlank()) {
            val byArtist = searchCache[mainArtist] ?: runCatching {
                CoreClient.io { search("$mainArtist songs", SearchFilter.SONGS) }.tracks.take(20)
            }.getOrDefault(emptyList()).also { searchCache[mainArtist] = it }
            addAll(byArtist)
        }

        val currentArtist = current.artists.firstOrNull()?.name?.lowercase().orEmpty()
        val currentAlbum = current.album?.name?.lowercase().orEmpty()
        val currentScript = scriptOf(current.title + " " + currentArtist)

        val scored = candidates.values.map { track ->
            var score = 0.0
            val names = track.artists.map { it.name.lowercase() }
            if (currentArtist.isNotBlank() && names.any { it == currentArtist }) {
                score += 5.0
            } else if (currentArtist.isNotBlank() && names.any {
                    it.contains(currentArtist) || currentArtist.contains(it)
                }) {
                score += 3.0
            }
            if (currentAlbum.isNotBlank() && track.album?.name?.lowercase() == currentAlbum) {
                score += 2.0
            }
            if (currentScript != 0 &&
                scriptOf(track.title + " " + track.artists.joinToString(" ") { it.name }) == currentScript
            ) {
                score += 1.0
            }
            score += (plays[track.id] ?: 0) * 0.3
            score -= (skips[track.id] ?: 0) * 0.8
            track to score
        }.sortedByDescending { it.second }

        return scored.map { it.first }.distinctBy { it.id }.take(10)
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
