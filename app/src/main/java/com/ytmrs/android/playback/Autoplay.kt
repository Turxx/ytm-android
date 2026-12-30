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
import org.json.JSONArray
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

/**
 * Songs already shown as suggestions. Suggestions skip these songs so the same
 * picks do not come back on every open or refresh. The list is capped and is
 * cleared only when there are no fresh songs left.
 */
object SuggestionMemory {
    private const val PREFS = "ytm_suggestion_memory"
    private const val KEY = "offered"
    private const val MAX = 240

    fun load(context: Context): Set<String> {
        val raw = prefs(context).getString(KEY, null) ?: return emptySet()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length())
                .map { arr.optString(it) }
                .filter { it.isNotBlank() }
                .toSet()
        }.getOrDefault(emptySet())
    }

    fun remember(context: Context, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        val list = loadList(context)
        for (track in tracks) {
            for (token in keysOf(track)) {
                list.remove(token)
                list.add(token)
            }
        }
        while (list.size > MAX) list.removeAt(0)
        prefs(context).edit().putString(KEY, JSONArray(list).toString()).apply()
    }

    fun clear(context: Context) {
        prefs(context).edit().remove(KEY).apply()
    }

    private fun loadList(context: Context): MutableList<String> {
        val raw = prefs(context).getString(KEY, null) ?: return ArrayList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }.toMutableList()
        }.getOrDefault(ArrayList())
    }

    private fun keysOf(track: Track): List<String> =
        listOf("id:" + track.id, "fp:" + Autoplay.fingerprint(track))

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/** Last.fm similar songs and similar artists. Works when LASTFM_API_KEY is set. */
object LastFmProvider {
    private const val API = "https://ws.audioscrobbler.com/2.0/"
    private val relatedCache = mutableMapOf<String, List<Track>>()
    private val artistCache = mutableMapOf<String, List<String>>()
    private val queryCache = mutableMapOf<String, Track>()

    suspend fun related(track: Track): List<Track> {
        val key = BuildConfig.LASTFM_API_KEY
        if (key.isBlank()) return emptyList()
        val artist = track.artists.firstOrNull()?.name ?: return emptyList()
        val cacheKey = track.id.ifBlank { artist.lowercase() + "|" + track.title.lowercase() }
        synchronized(relatedCache) { relatedCache[cacheKey] }?.let { return it }
        val url = API + "?method=track.getsimilar" +
            "&artist=" + enc(artist) +
            "&track=" + enc(track.title) +
            "&limit=20&api_key=" + enc(key) + "&format=json"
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
                    val cached = synchronized(queryCache) { queryCache[q] }
                    cached ?: runCatching {
                        CoreClient.io { search(q, SearchFilter.SONGS) }.tracks.firstOrNull()
                    }.getOrNull()?.also {
                        synchronized(queryCache) {
                            if (queryCache.size >= 200) queryCache.clear()
                            queryCache[q] = it
                        }
                    }
                }
            }.awaitAll()
        }
        val result = found.filterNotNull().distinctBy { it.id }
        synchronized(relatedCache) {
            if (relatedCache.size >= 64) relatedCache.clear()
            relatedCache[cacheKey] = result
        }
        return result
    }

    suspend fun similarArtists(track: Track): List<String> {
        val key = BuildConfig.LASTFM_API_KEY
        if (key.isBlank()) return emptyList()
        val artist = track.artists.firstOrNull()?.name ?: return emptyList()
        val cacheKey = artist.lowercase()
        synchronized(artistCache) { artistCache[cacheKey] }?.let { return it }
        val url = API + "?method=artist.getsimilar" +
            "&artist=" + enc(artist) +
            "&limit=8&api_key=" + enc(key) + "&format=json"
        val body = withContext(Dispatchers.IO) { httpGet(url) } ?: return emptyList()
        val result = try {
            val arr = JSONObject(body).optJSONObject("similarartists")
                ?.optJSONArray("artist") ?: return emptyList()
            (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.optString("name")?.trim()?.takeIf { it.isNotBlank() }
            }.filterNot { it.equals(artist, ignoreCase = true) }
        } catch (_: Exception) {
            emptyList()
        }
        synchronized(artistCache) {
            if (artistCache.size >= 64) artistCache.clear()
            artistCache[cacheKey] = result
        }
        return result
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
 * Builds a radio-like queue of songs that fit the current song. Like the large
 * streaming services it blends several signals: Last.fm similar tracks and
 * artists, the current and credited artists, songs on the phone, listening
 * history, YouTube Music history and recent plays. Skips lower a song's score,
 * plays raise it, language and length matching help, and picks are capped per
 * artist. Songs in the queue, recent history and songs already suggested are
 * excluded so the same songs do not repeat.
 */
object Autoplay {
    private val searchCache = mutableMapOf<String, List<Track>>()

    private data class Stats(
        val plays: Int = 0,
        val skips: Int = 0
    )

    suspend fun recommend(
        context: Context,
        current: Track,
        queue: List<Track>,
        limit: Int = 10,
        perArtist: Int = 2
    ): List<Track> = recommendInternal(
        context.applicationContext, current, queue, limit, perArtist,
        avoidIds = emptySet(), avoidFps = emptySet()
    )

    /**
     * Suggestions for the companion dialog. Songs already shown in earlier
     * suggestions are skipped until the fresh pool runs out.
     */
    suspend fun suggest(
        context: Context,
        current: Track,
        queue: List<Track>,
        limit: Int = 3
    ): List<Track> {
        val app = context.applicationContext
        val offered = SuggestionMemory.load(app)
        val avoidIds = offered.filter { it.startsWith("id:") }
            .map { it.removePrefix("id:") }.toSet()
        val avoidFps = offered.filter { it.startsWith("fp:") }
            .map { it.removePrefix("fp:") }.toSet()
        var picks = recommendInternal(app, current, queue, limit, 1, avoidIds, avoidFps)
        if (picks.isEmpty() && offered.isNotEmpty()) {
            SuggestionMemory.clear(app)
            picks = recommendInternal(app, current, queue, limit, 1, emptySet(), emptySet())
            SuggestionMemory.remember(app, picks)
            return picks
        }
        SuggestionMemory.remember(app, picks)
        return picks
    }

    private suspend fun recommendInternal(
        app: Context,
        current: Track,
        queue: List<Track>,
        limit: Int,
        perArtist: Int,
        avoidIds: Set<String>,
        avoidFps: Set<String>
    ): List<Track> {
        if (limit <= 0) return emptyList()
        val window = AutoplayPrefs.window(app)
        val excludeIds = mutableSetOf<String>()
        excludeIds += current.id
        excludeIds += queue.map { it.id }
        val recentIds = withContext(Dispatchers.IO) {
            runCatching { HistoryDb.get(app).dao().recentIds(window) }.getOrDefault(emptyList())
        }
        excludeIds += recentIds

        val excludeFps = mutableSetOf<String>()
        excludeFps += fingerprint(current)
        queue.forEach { excludeFps += fingerprint(it) }

        val candidates = LinkedHashMap<String, Track>()
        val seenFps = mutableSetOf<String>()
        val bonus = HashMap<String, Double>()
        fun add(list: List<Track>, weight: Double) {
            for (t in list) {
                if (t.id.isBlank() || t.id in excludeIds) continue
                val fp = fingerprint(t)
                if (fp.isNotBlank() && !seenFps.add(fp)) continue
                if (!candidates.containsKey(t.id)) {
                    candidates[t.id] = t
                    bonus[t.id] = weight
                } else if (weight > (bonus[t.id] ?: 0.0)) bonus[t.id] = weight
            }
        }

        // Last.fm similar songs and similar artists: the main discovery source.
        val lastFm = coroutineScope {
            val related = async {
                runCatching { LastFmProvider.related(current) }.getOrDefault(emptyList())
            }
            val artists = async {
                runCatching { LastFmProvider.similarArtists(current) }.getOrDefault(emptyList())
            }
            related.await() to artists.await()
        }

        // Listening history: plays raise a song, skips lower it.
        val rows = withContext(Dispatchers.IO) {
            runCatching { HistoryDb.get(app).dao().recentRows(400) }.getOrDefault(emptyList())
        }
        val stats = HashMap<String, Stats>()
        val historyTracks = ArrayList<Track>()
        for ((index, row) in rows.withIndex()) {
            val track = runCatching {
                TrackJson.fromJson(JSONObject(row.trackJson))
            }.getOrNull() ?: continue
            val s = stats[track.id] ?: Stats()
            stats[track.id] = if (row.skipped) s.copy(skips = s.skips + 1) else s.copy(plays = s.plays + 1)
            historyTracks += track
            if (index < window) excludeFps += fingerprint(track)
        }
        seenFps += excludeFps
        add(lastFm.first, 2.6)
        add(historyTracks, 0.4)
        add(LocalLibrary.tracks.map { LocalLibrary.toTrack(it) }, 0.5)
        add(RecentStore.load(app), 0.3)
        if (CoreClient.ytm.signedIn()) {
            val hist = runCatching { CoreClient.io { history() } }.getOrNull()
            if (hist != null) add(hist, 0.9)
        }

        // Songs by the main artist, other credited artists and similar artists.
        val currentArtistNames = current.artists
            .map { it.name.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
            .take(3)
        val similarArtistNames = lastFm.second
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .filterNot { name -> currentArtistNames.any { it.equals(name, ignoreCase = true) } }
            .distinctBy { it.lowercase() }
            .take(4)
        val searchNames = currentArtistNames.map { it to 1.2 } +
            similarArtistNames.map { it to 1.8 }
        if (searchNames.isNotEmpty()) {
            val searched = coroutineScope {
                searchNames.mapIndexed { index, (name, weight) ->
                    async {
                        val key = name.lowercase()
                        val cached = synchronized(searchCache) { searchCache[key] }
                        val list = cached ?: runCatching {
                            CoreClient.io { search("$name songs", SearchFilter.SONGS) }.tracks.take(20)
                        }.getOrDefault(emptyList()).also {
                            synchronized(searchCache) { searchCache[key] = it }
                        }
                        Triple(index, list, weight)
                    }
                }.awaitAll()
            }
            for ((_, list, weight) in searched) {
                add(list, weight)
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
            val mainMatch = mainArtist.isNotBlank() && names.any { it == mainArtist }
            val artistMatch = when {
                mainMatch -> 3.0
                currentArtists.isNotEmpty() && names.any { it in currentArtists } -> 2.5
                mainArtist.isNotBlank() && names.any {
                    it.length > 2 && (it.contains(mainArtist) || mainArtist.contains(it))
                } -> 1.2
                else -> 0.0
            }
            score += artistMatch
            if (currentAlbum.isNotBlank() && track.album?.name?.lowercase() == currentAlbum) {
                score += 1.5
            }
            if (currentScript != 0 &&
                scriptOf(track.title + " " + track.artists.joinToString(" ") { it.name }) == currentScript
            ) {
                score += 1.2
            }
            val st = stats[track.id]
            if (st != null) {
                score += minOf(st.plays, 6) * 0.5
                score -= st.skips * 2.0
            }
            val isLocal = LocalLibrary.isLocal(track.id)
            // Songs on the phone start at once, so they make good picks.
            if (isLocal) score += 0.5
            // Discovery: mix in songs that are new to the listener and not by
            // the same artist, like a radio station does.
            if (!mainMatch && !isLocal && st == null && artistMatch == 0.0) {
                score += 0.8
            }
            val sec = track.duration?.toLong() ?: 0L
            if (currentSec in 60..900 && sec in 20..1800) {
                score -= (abs(sec - currentSec).toDouble() / 180.0).coerceAtMost(1.5)
            }
            // A small varied offset keeps equal songs from always ranking the same.
            score += ((track.id.hashCode() and 0x7fffffff) % 100) / 1000.0
            track to score
        }.sortedByDescending { it.second }

        // Fresh songs first, then previously offered songs only if needed.
        val picks = ArrayList<Track>(limit)
        val perArtistCount = HashMap<String, Int>()
        val fresh = scored.filterNot { (track, _) ->
            track.id in avoidIds || fingerprint(track) in avoidFps
        }
        val old = scored.filter { (track, _) ->
            track.id in avoidIds || fingerprint(track) in avoidFps
        }
        addPicks(fresh, picks, perArtistCount, limit, perArtist)
        if (picks.size < limit) addPicks(old, picks, perArtistCount, limit, perArtist)
        return picks.distinctBy { it.id }.take(limit)
    }

    /** Pick in ranked order with a cap per credited artist, then fill if needed. */
    private fun addPicks(
        ranked: List<Pair<Track, Double>>,
        picks: MutableList<Track>,
        perArtistCount: MutableMap<String, Int>,
        limit: Int,
        cap: Int
    ) {
        val leftover = ArrayList<Track>()
        for ((track, _) in ranked) {
            if (picks.size >= limit) return
            val keys = track.artists
                .map { it.name.trim().lowercase() }
                .filter { it.isNotBlank() }
                .distinct()
            if (keys.any { (perArtistCount[it] ?: 0) >= cap }) {
                leftover += track
                continue
            }
            picks += track
            keys.forEach { perArtistCount[it] = (perArtistCount[it] ?: 0) + 1 }
        }
        for (track in leftover) {
            if (picks.size >= limit) break
            picks += track
        }
    }

    /** Same song check across different video IDs and title variants. */
    fun fingerprint(track: Track): String {
        val title = normTitle(track.title)
        val artist = normalize(track.artists.firstOrNull()?.name.orEmpty())
        if (title.isBlank()) return "id:" + track.id
        return title + "|" + artist
    }

    private fun normTitle(raw: String): String {
        val noBrackets = raw.lowercase()
            .replace(Regex("\\([^)]*\\)|\\[[^\\]]*\\]"), " ")
            .replace(Regex("\\s+-\\s+.*$"), " ")
        return normalize(noBrackets)
    }

    private fun normalize(raw: String): String =
        raw.lowercase()
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()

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
