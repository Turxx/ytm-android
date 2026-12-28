package com.ytmrs.android

import android.content.Context
import com.ytmrs.core.SearchFilter
import com.ytmrs.core.Shelf
import com.ytmrs.core.ShelfKind
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.util.Locale
import java.util.TimeZone

/** One shelf in a region's Home feed: a search query and how to show its hits. */
data class RegionQuery(
    val title: String,
    val query: String,
    val albums: Boolean = false
)

/** A place whose songs the Home page suggests. */
data class Region(
    val id: String,
    val label: String,
    val queries: List<RegionQuery>,
    val trendingTitle: String = "Trending in $label",
    val trendingQuery: String = "$label trending songs"
)

object HomeRegions {
    private const val PREFS = "ytm_home"
    private const val KEY_REGION = "region"

    val REGIONS: List<Region> = listOf(
        Region(
            id = "tamilnadu",
            label = "Tamil Nadu",
            queries = listOf(
                RegionQuery("Top picks for you", "Tamil new songs"),
                RegionQuery("New Tamil releases", "Tamil new albums", albums = true),
                RegionQuery("Tamil hits", "Tamil hit songs"),
                RegionQuery("Tamil melodies", "Tamil melody songs")
            ),
            trendingTitle = "Trending in Tamil Nadu",
            trendingQuery = "Tamil trending songs"
        ),
        Region(
            id = "kerala",
            label = "Kerala",
            queries = listOf(
                RegionQuery("Top picks for you", "Malayalam new songs"),
                RegionQuery("New Malayalam releases", "Malayalam new albums", albums = true),
                RegionQuery("Malayalam hits", "Malayalam hit songs"),
                RegionQuery("Malayalam melodies", "Malayalam melody songs")
            ),
            trendingTitle = "Trending in Kerala",
            trendingQuery = "Malayalam trending songs"
        ),
        Region(
            id = "telangana",
            label = "Telangana",
            queries = listOf(
                RegionQuery("Top picks for you", "Telugu new songs"),
                RegionQuery("New Telugu releases", "Telugu new albums", albums = true),
                RegionQuery("Telugu hits", "Telugu hit songs"),
                RegionQuery("Telugu mass songs", "Telugu mass songs")
            ),
            trendingTitle = "Trending in Telangana",
            trendingQuery = "Telugu trending songs"
        ),
        Region(
            id = "andhra",
            label = "Andhra Pradesh",
            queries = listOf(
                RegionQuery("Top picks for you", "Telugu latest songs"),
                RegionQuery("New Telugu releases", "Telugu new albums", albums = true),
                RegionQuery("Telugu hits", "Telugu hit songs"),
                RegionQuery("Telugu melodies", "Telugu melody songs")
            ),
            trendingTitle = "Trending in Andhra Pradesh",
            trendingQuery = "Telugu trending songs"
        ),
        Region(
            id = "karnataka",
            label = "Karnataka",
            queries = listOf(
                RegionQuery("Top picks for you", "Kannada new songs"),
                RegionQuery("New Kannada releases", "Kannada new albums", albums = true),
                RegionQuery("Kannada hits", "Kannada hit songs"),
                RegionQuery("Kannada melodies", "Kannada melody songs")
            ),
            trendingTitle = "Trending in Karnataka",
            trendingQuery = "Kannada trending songs"
        ),
        Region(
            id = "allindia",
            label = "All India",
            queries = listOf(
                RegionQuery("Top picks for you", "Bollywood new songs"),
                RegionQuery("New Hindi releases", "Hindi new albums", albums = true),
                RegionQuery("Hindi hits", "Hindi hit songs"),
                RegionQuery("Punjabi hits", "Punjabi hit songs")
            ),
            trendingTitle = "Trending across India",
            trendingQuery = "Hindi Punjabi trending songs"
        ),
        Region(
            id = "global",
            label = "Global",
            queries = listOf(
                RegionQuery("Top picks for you", "Top hits"),
                RegionQuery("New releases", "New music albums", albums = true),
                RegionQuery("Pop hits", "Pop hit songs"),
                RegionQuery("English hits", "English hit songs")
            ),
            trendingTitle = "Global top hits",
            trendingQuery = "Global top songs"
        )
    )

    /** The region picked before, or one guessed from the phone's language and time zone. */
    fun region(context: Context): Region {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_REGION, null)
        if (saved != null) REGIONS.firstOrNull { it.id == saved }?.let { return it }
        return REGIONS.firstOrNull { it.id == detectedId() } ?: REGIONS.last()
    }

    fun select(context: Context, region: Region) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_REGION, region.id).apply()
    }

    /** Guess the state/region from the phone language, then the time zone. */
    fun detectedId(): String {
        return when (Locale.getDefault().language.lowercase()) {
            "ta" -> "tamilnadu"
            "ml" -> "kerala"
            "te" -> "telangana"
            "kn" -> "karnataka"
            "hi", "mr", "bn", "gu", "pa", "or", "as", "ur" -> "allindia"
            else -> {
                val tz = TimeZone.getDefault().id
                when {
                    tz.contains("Kolkata") || tz.contains("Calcutta") ||
                        tz.contains("Chennai") || tz.contains("Kerala") -> "allindia"
                    else -> "global"
                }
            }
        }
    }

    /** Loads the region's shelves from YouTube Music searches. */
    suspend fun loadShelves(region: Region): List<Shelf> = coroutineScope {
        region.queries.map { q ->
            async {
                try {
                    if (q.albums) {
                        val page = CoreClient.io { search(q.query, SearchFilter.ALBUMS) }
                        val cards = page.cards.take(12)
                        if (cards.isNotEmpty()) {
                            Shelf(
                                title = q.title,
                                strapline = null,
                                strapThumb = null,
                                speedDial = false,
                                kind = ShelfKind.Cards(cards)
                            )
                        } else {
                            val songs = CoreClient.io { search(q.query, SearchFilter.SONGS) }
                            Shelf(
                                title = q.title,
                                strapline = null,
                                strapThumb = null,
                                speedDial = false,
                                kind = ShelfKind.Songs(songs.tracks.take(12), 0u, false)
                            )
                        }
                    } else {
                        val page = CoreClient.io { search(q.query, SearchFilter.SONGS) }
                        Shelf(
                            title = q.title,
                            strapline = null,
                            strapThumb = null,
                            speedDial = false,
                            kind = ShelfKind.Songs(page.tracks.take(12), 0u, false)
                        )
                    }
                } catch (_: Exception) {
                    null
                }
            }
        }.awaitAll().filterNotNull().filter { shelf ->
            when (val kind = shelf.kind) {
                is ShelfKind.Cards -> kind.cards.isNotEmpty()
                is ShelfKind.Songs -> kind.tracks.isNotEmpty()
            }
        }
    }
}
