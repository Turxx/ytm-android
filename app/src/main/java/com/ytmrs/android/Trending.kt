package com.ytmrs.android

import android.content.Context
import com.ytmrs.android.playback.Autoplay
import com.ytmrs.core.SearchFilter
import com.ytmrs.core.Shelf
import com.ytmrs.core.ShelfKind
import com.ytmrs.core.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Trending song shelves for the Home page: worldwide, India, and the chosen
 * location. Charts come from Apple Music's public most-played feeds. Each song
 * is matched to a playable YouTube Music track. Regional shelves use a local
 * trending search so they follow the language of the selected place.
 * Results are cached on disk for a few hours so Home opens fast.
 */
object Trending {
    private const val PREFS = "ytm_trending_cache"
    private const val TTL_MS = 3 * 60 * 60 * 1000L
    private const val SHELF_SIZE = 10

    private data class Hit(val artist: String, val title: String)

    suspend fun load(
        context: Context,
        region: Region,
        force: Boolean = false,
        onShelf: (Int, Shelf) -> Unit = { _, _ -> }
    ): List<Shelf> {
        val app = context.applicationContext
        val specs = listOf(
            Triple("worldwide", "Trending worldwide", "Top global songs"),
            Triple("india", "Trending in India", "Trending songs India"),
            Triple("region:${region.id}", region.trendingTitle, region.trendingQuery)
        )
        val results = arrayOfNulls<Shelf>(specs.size)
        coroutineScope {
            specs.forEachIndexed { index, (key, title, fallbackQuery) ->
                launch {
                    val cached = if (!force) readCache(app, key) else null
                    val tracks = cached ?: fetch(key, region, fallbackQuery).also {
                        if (it.isNotEmpty()) writeCache(app, key, it)
                    }
                    if (tracks.isNotEmpty()) {
                        val shelf = Shelf(
                            title = title,
                            strapline = null,
                            strapThumb = null,
                            speedDial = false,
                            kind = ShelfKind.Songs(tracks.take(SHELF_SIZE), 0u, false)
                        )
                        results[index] = shelf
                        onShelf(index, shelf)
                    }
                }
            }
        }
        return results.filterNotNull()
    }

    private suspend fun fetch(key: String, region: Region, fallbackQuery: String): List<Track> {
        if (key.startsWith("region:")) {
            return searchShelf(fallbackQuery)
        }
        val hits = if (key == "worldwide") {
                            val countries = listOf("us", "gb", "in")
                val lists = coroutineScope {
                    countries.map { country ->
                        async { appleHits(country, 15) }
                    }.awaitAll()
                }
                mergeRoundRobin(lists).take(SHELF_SIZE)
            } else {
                appleHits("in", 20).take(SHELF_SIZE)
            }
        val tracks = resolve(hits)
        if (tracks.size >= 4) return tracks
        // Chart feed failed or changed: fall back to a trending search.
        return searchShelf(fallbackQuery)
    }

    private suspend fun resolve(hits: List<Hit>): List<Track> = coroutineScope {
        hits.map { hit ->
            async {
                val q = listOf(hit.artist, hit.title)
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
                runCatching {
                    CoreClient.io { search(q, SearchFilter.SONGS) }.tracks.firstOrNull()
                }.getOrNull()
            }
        }.awaitAll()
            .filterNotNull()
            .distinctBy { it.id }
            .distinctBy { Autoplay.fingerprint(it) }
    }

    private suspend fun searchShelf(query: String): List<Track> =
        runCatching {
            CoreClient.io { search(query, SearchFilter.SONGS) }.tracks.take(SHELF_SIZE)
        }.getOrDefault(emptyList())

    /** Top songs from one Apple Music country storefront. */
    private suspend fun appleHits(country: String, limit: Int): List<Hit> =
        withContext(Dispatchers.IO) {
            val url = "https://rss.applemarketingtools.com/api/v2/$country/music/most-played/$limit/songs.json"
            val body = httpGet(url) ?: return@withContext emptyList()
            try {
                val arr = JSONObject(body).optJSONObject("feed")
                    ?.optJSONArray("results") ?: return@withContext emptyList()
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val title = o.optString("name").trim()
                    val artist = o.optString("artistName").trim()
                    if (title.isBlank() || artist.isBlank()) null else Hit(artist, title)
                }
            } catch (_: Exception) {
                emptyList()
            }
        }

    /** Mix charts from several countries one by one, without duplicates. */
    private fun mergeRoundRobin(lists: List<List<Hit>>): List<Hit> {
        val out = ArrayList<Hit>()
        val seen = HashSet<String>()
        val max = lists.maxOfOrNull { it.size } ?: 0
        for (i in 0 until max) {
            for (list in lists) {
                val hit = list.getOrNull(i) ?: continue
                val key = (hit.title + "|" + hit.artist).lowercase()
                if (seen.add(key)) out += hit
            }
        }
        return out
    }

    private fun readCache(context: Context, key: String): List<Track>? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val at = prefs.getLong("${key}_at", 0L)
        if (at <= 0L || System.currentTimeMillis() - at > TTL_MS) return null
        val raw = prefs.getString(key, null) ?: return null
        return TrackJson.listFromJson(raw).takeIf { it.isNotEmpty() }
    }

    private fun writeCache(context: Context, key: String, tracks: List<Track>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putLong("${key}_at", System.currentTimeMillis())
            .putString(key, TrackJson.listToJson(tracks))
            .apply()
    }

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
