package com.ytmrs.android.ui

import android.content.Context
import com.ytmrs.core.Card
import com.ytmrs.core.Link
import com.ytmrs.core.SearchFilter
import com.ytmrs.core.SearchLead
import com.ytmrs.core.Spelling
import com.ytmrs.core.Target
import com.ytmrs.core.Thumb
import com.ytmrs.core.Track
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A search screen snapshot that survives app restarts. */
data class SavedSearch(
    val query: String,
    val submittedQuery: String,
    val tabIndex: Int,
    val ui: SearchUi
)

/** Saves the last search results on the phone so they show again after a restart. */
object SearchStore {
    private const val FILE = "search_state.json"

    private fun file(context: Context) = File(context.applicationContext.filesDir, FILE)

    fun save(context: Context, query: String, submitted: String, tabIndex: Int, ui: SearchUi) {
        if (submitted.isBlank()) return
        runCatching {
            val json = JSONObject()
            json.put("query", query)
            json.put("submitted", submitted)
            json.put("tab", tabIndex)
            json.put("lead", ui.lead?.let { leadJson(it) } ?: JSONObject.NULL)
            json.put("tracks", JSONArray().apply { ui.tracks.forEach { put(trackJson(it)) } })
            json.put("cards", JSONArray().apply { ui.cards.forEach { put(cardJson(it)) } })
            json.put("continuation", ui.continuation ?: JSONObject.NULL)
            json.put("filter", ui.currentFilter?.name ?: JSONObject.NULL)
            val tmp = File(file(context).parentFile, "$FILE.tmp")
            tmp.writeText(json.toString())
            tmp.renameTo(file(context))
        }
    }

    fun clear(context: Context) {
        runCatching { file(context).delete() }
    }

    fun load(context: Context): SavedSearch? {
        return runCatching {
            val f = file(context)
            if (!f.exists()) return null
            val json = JSONObject(f.readText())
            val submitted = json.optString("submitted")
            if (submitted.isBlank()) return null
            val leadJson = json.optJSONObject("lead")
            val filterName = json.optString("filter").takeIf { it.isNotBlank() && it != "null" }
            val filter = filterName?.let { name ->
                SearchFilter.values().firstOrNull { it.name == name }
            }
            SavedSearch(
                query = json.optString("query", submitted),
                submittedQuery = submitted,
                tabIndex = json.optInt("tab", 0),
                ui = SearchUi(
                    lead = leadJson?.let { leadFrom(it) },
                    tracks = json.optJSONArray("tracks")?.let { tracksFrom(it) } ?: emptyList(),
                    cards = json.optJSONArray("cards")?.let { cardsFrom(it) } ?: emptyList(),
                    continuation = json.optString("continuation").takeIf { it.isNotBlank() && it != "null" },
                    currentFilter = filter
                )
            )
        }.getOrNull()
    }

    private fun linkJson(link: Link) = JSONObject().apply {
        put("name", link.name)
        put("id", link.id ?: JSONObject.NULL)
    }

    private fun linkFrom(json: JSONObject): Link = Link(
        name = json.optString("name"),
        id = json.optString("id").takeIf { it.isNotBlank() && it != "null" }
    )

    private fun thumbJson(thumb: Thumb) = JSONObject().apply {
        put("url", thumb.url)
        put("width", thumb.width.toLong())
        put("height", thumb.height.toLong())
    }

    private fun thumbFrom(json: JSONObject): Thumb = Thumb(
        url = json.optString("url"),
        width = json.optLong("width").coerceAtLeast(0).toUInt(),
        height = json.optLong("height").coerceAtLeast(0).toUInt()
    )

    private fun thumbsJson(thumbs: List<Thumb>) =
        JSONArray().apply { thumbs.forEach { put(thumbJson(it)) } }

    private fun thumbsFrom(json: JSONArray?): List<Thumb> {
        if (json == null) return emptyList()
        return (0 until json.length()).mapNotNull { i -> json.optJSONObject(i)?.let { thumbFrom(it) } }
    }

    private fun targetJson(target: Target): JSONObject = JSONObject().apply {
        when (target) {
            is Target.Song -> {
                put("kind", "song")
                put("track", trackJson(target.v1))
            }
            is Target.Album -> {
                put("kind", "album")
                put("id", target.v1)
            }
            is Target.Playlist -> {
                put("kind", "playlist")
                put("id", target.v1)
            }
            is Target.Artist -> {
                put("kind", "artist")
                put("id", target.v1)
            }
        }
    }

    private fun targetFrom(json: JSONObject): Target? = when (json.optString("kind")) {
        "song" -> json.optJSONObject("track")?.let { Target.Song(trackFrom(it)) }
        "album" -> Target.Album(json.optString("id"))
        "playlist" -> Target.Playlist(json.optString("id"))
        "artist" -> Target.Artist(json.optString("id"))
        else -> null
    }

    private fun trackJson(track: Track) = JSONObject().apply {
        put("id", track.id)
        put("title", track.title)
        put("artists", JSONArray().apply { track.artists.forEach { put(linkJson(it)) } })
        put("album", track.album?.let { linkJson(it) } ?: JSONObject.NULL)
        put("duration", track.duration?.toLong() ?: JSONObject.NULL)
        put("thumbs", thumbsJson(track.thumbs))
        put("trackNr", track.trackNr?.toLong() ?: JSONObject.NULL)
        put("plays", track.plays?.toLong() ?: JSONObject.NULL)
        put("musicVideo", track.musicVideo)
        put("video", track.video)
        put("explicit", track.explicit)
    }

    private fun trackFrom(json: JSONObject): Track {
        val artistsJson = json.optJSONArray("artists")
        val artists = if (artistsJson == null) emptyList() else
            (0 until artistsJson.length()).mapNotNull { i ->
                artistsJson.optJSONObject(i)?.let { linkFrom(it) }
            }
        return Track(
            id = json.optString("id"),
            title = json.optString("title"),
            artists = artists,
            album = json.optJSONObject("album")?.let { linkFrom(it) },
            duration = json.optLongOrNull("duration")?.toUInt(),
            thumbs = thumbsFrom(json.optJSONArray("thumbs")),
            trackNr = json.optLongOrNull("trackNr")?.toUInt(),
            plays = json.optLongOrNull("plays")?.toULong(),
            musicVideo = json.optBoolean("musicVideo"),
            video = json.optBoolean("video"),
            explicit = json.optBoolean("explicit")
        )
    }

    private fun tracksFrom(json: JSONArray?): List<Track> {
        if (json == null) return emptyList()
        return (0 until json.length()).mapNotNull { i -> json.optJSONObject(i)?.let { trackFrom(it) } }
    }

    private fun cardJson(card: Card) = JSONObject().apply {
        put("title", card.title)
        put("subtitle", card.subtitle)
        put("thumbs", thumbsJson(card.thumbs))
        put("target", targetJson(card.target))
        put("round", card.round)
        put("links", JSONArray().apply { card.links.forEach { put(linkJson(it)) } })
        put("album", card.album ?: JSONObject.NULL)
    }

    private fun cardFrom(json: JSONObject): Card? {
        val target = json.optJSONObject("target")?.let { targetFrom(it) } ?: return null
        val linksJson = json.optJSONArray("links")
        val links = if (linksJson == null) emptyList() else
            (0 until linksJson.length()).mapNotNull { i ->
                linksJson.optJSONObject(i)?.let { linkFrom(it) }
            }
        return Card(
            title = json.optString("title"),
            subtitle = json.optString("subtitle"),
            thumbs = thumbsFrom(json.optJSONArray("thumbs")),
            target = target,
            round = json.optBoolean("round"),
            links = links,
            album = json.optString("album").takeIf { it.isNotBlank() && it != "null" }
        )
    }

    private fun cardsFrom(json: JSONArray?): List<Card> {
        if (json == null) return emptyList()
        return (0 until json.length()).mapNotNull { i -> json.optJSONObject(i)?.let { cardFrom(it) } }
    }

    private fun leadJson(lead: SearchLead) = JSONObject().apply {
        put("top", lead.top?.let { cardJson(it) } ?: JSONObject.NULL)
        put("spelling", lead.spelling?.let { spelling ->
            JSONObject().apply {
                put("kind", if (spelling is Spelling.ShowingFor) "showing" else "meant")
                put("text", when (spelling) {
                    is Spelling.ShowingFor -> spelling.v1
                    is Spelling.DidYouMean -> spelling.v1
                })
            }
        } ?: JSONObject.NULL)
        put("artists", JSONArray().apply { lead.artists.forEach { put(cardJson(it)) } })
        put("albums", JSONArray().apply { lead.albums.forEach { put(cardJson(it)) } })
        put("playlists", JSONArray().apply { lead.playlists.forEach { put(cardJson(it)) } })
    }

    private fun leadFrom(json: JSONObject): SearchLead {
        val spellingJson = json.optJSONObject("spelling")
        val spelling = spellingJson?.let {
            val text = it.optString("text")
            if (it.optString("kind") == "meant") Spelling.DidYouMean(text)
            else Spelling.ShowingFor(text)
        }
        return SearchLead(
            top = json.optJSONObject("top")?.let { cardFrom(it) },
            spelling = spelling,
            artists = cardsFrom(json.optJSONArray("artists")),
            albums = cardsFrom(json.optJSONArray("albums")),
            playlists = cardsFrom(json.optJSONArray("playlists"))
        )
    }

    private fun JSONObject.optLongOrNull(key: String): Long? {
        if (!has(key) || isNull(key)) return null
        return optLong(key)
    }
}
