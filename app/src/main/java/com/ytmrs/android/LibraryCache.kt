package com.ytmrs.android

import android.content.Context
import com.ytmrs.android.ui.LibraryContent
import com.ytmrs.android.ui.LibraryTab
import com.ytmrs.core.Card
import com.ytmrs.core.Link
import com.ytmrs.core.Target
import com.ytmrs.core.Thumb
import com.ytmrs.core.Track
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Last loaded YouTube library per tab, so it stays readable offline. */
object LibraryCache {
    private const val FILE = "library_cache.json"

    fun load(context: Context, tab: LibraryTab): LibraryContent? {
        val root = read(context)
        val entry = root.optJSONObject(tab.name) ?: return null
        val items = entry.optJSONArray("items") ?: return null
        return runCatching {
            when (entry.optString("kind")) {
                "tracks" -> LibraryContent.Tracks(
                    (0 until items.length()).mapNotNull { i ->
                        items.optJSONObject(i)?.let { TrackJson.fromJson(it) }
                    }
                )
                "cards" -> LibraryContent.Cards(
                    (0 until items.length()).mapNotNull { i ->
                        items.optJSONObject(i)?.let { cardFromJson(it) }
                    }
                )
                else -> null
            }
        }.getOrNull()
    }

    fun save(context: Context, tab: LibraryTab, content: LibraryContent) {
        val root = read(context)
        val entry = JSONObject()
        when (content) {
            is LibraryContent.Tracks -> {
                entry.put("kind", "tracks")
                entry.put("items", JSONArray().apply {
                    content.items.forEach { put(TrackJson.toJson(it)) }
                })
            }
            is LibraryContent.Cards -> {
                entry.put("kind", "cards")
                entry.put("items", JSONArray().apply {
                    content.items.forEach { put(cardToJson(it)) }
                })
            }
        }
        root.put(tab.name, entry)
        runCatching { File(context.applicationContext.filesDir, FILE).writeText(root.toString()) }
    }

    fun clear(context: Context) {
        runCatching { File(context.applicationContext.filesDir, FILE).delete() }
    }

    private fun read(context: Context): JSONObject {
        val file = File(context.applicationContext.filesDir, FILE)
        if (!file.exists()) return JSONObject()
        return runCatching { JSONObject(file.readText()) }.getOrDefault(JSONObject())
    }

    private fun cardToJson(card: Card): JSONObject = JSONObject().apply {
        put("title", card.title)
        put("subtitle", card.subtitle)
        put("round", card.round)
        put("album", card.album ?: JSONObject.NULL)
        put("thumbs", JSONArray().apply {
            card.thumbs.forEach { put(thumbToJson(it)) }
        })
        put("links", JSONArray().apply {
            card.links.forEach { link ->
                put(JSONObject().apply {
                    put("name", link.name)
                    put("id", link.id ?: JSONObject.NULL)
                })
            }
        })
        put("target", targetToJson(card.target))
    }

    private fun cardFromJson(obj: JSONObject): Card? {
        val target = targetFromJson(obj.optJSONObject("target")) ?: return null
        val thumbs = mutableListOf<Thumb>()
        obj.optJSONArray("thumbs")?.let { arr ->
            for (i in 0 until arr.length()) {
                val t = arr.optJSONObject(i) ?: continue
                val url = t.optString("url", "")
                if (url.isNotBlank()) {
                    thumbs.add(Thumb(url, t.optInt("width", 0).toUInt(), t.optInt("height", 0).toUInt()))
                }
            }
        }
        val links = mutableListOf<Link>()
        obj.optJSONArray("links")?.let { arr ->
            for (i in 0 until arr.length()) {
                val l = arr.optJSONObject(i) ?: continue
                links.add(
                    Link(
                        l.optString("name", ""),
                        if (l.has("id") && !l.isNull("id")) l.optString("id").takeIf { it.isNotBlank() } else null
                    )
                )
            }
        }
        return Card(
            title = obj.optString("title", ""),
            subtitle = obj.optString("subtitle", ""),
            thumbs = thumbs,
            target = target,
            round = obj.optBoolean("round", false),
            links = links,
            album = if (obj.has("album") && !obj.isNull("album")) obj.optString("album").takeIf { it.isNotBlank() } else null
        )
    }

    private fun thumbToJson(thumb: Thumb): JSONObject = JSONObject().apply {
        put("url", thumb.url)
        put("width", thumb.width.toLong())
        put("height", thumb.height.toLong())
    }

    private fun targetToJson(target: Target): JSONObject = JSONObject().apply {
        when (target) {
            is Target.Song -> {
                put("kind", "song")
                put("track", TrackJson.toJson(target.v1))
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

    private fun targetFromJson(obj: JSONObject?): Target? {
        if (obj == null) return null
        return when (obj.optString("kind")) {
            "song" -> obj.optJSONObject("track")?.let { TrackJson.fromJson(it) }?.let { Target.Song(it) }
            "album" -> Target.Album(obj.optString("id", ""))
            "playlist" -> Target.Playlist(obj.optString("id", ""))
            "artist" -> Target.Artist(obj.optString("id", ""))
            else -> null
        }
    }
}
