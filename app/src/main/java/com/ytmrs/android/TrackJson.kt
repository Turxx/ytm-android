package com.ytmrs.android

import com.ytmrs.core.Link
import com.ytmrs.core.Thumb
import com.ytmrs.core.Track
import org.json.JSONArray
import org.json.JSONObject

/** JSON for storing recent songs and sending songs in Listen Together rooms. */
object TrackJson {
    fun toJson(track: Track): JSONObject {
        val obj = JSONObject()
        obj.put("id", track.id)
        obj.put("title", track.title)
        obj.put("artists", JSONArray().apply {
            for (a in track.artists) {
                put(JSONObject().apply {
                    put("name", a.name)
                    if (a.id != null) put("id", a.id) else put("id", JSONObject.NULL)
                })
            }
        })
        track.album?.let { album ->
            obj.put("album", JSONObject().apply {
                put("name", album.name)
                if (album.id != null) put("id", album.id) else put("id", JSONObject.NULL)
            })
        }
        track.duration?.let { obj.put("duration", it.toLong()) }
        obj.put("thumbs", JSONArray().apply {
            for (t in track.thumbs) {
                put(JSONObject().apply {
                    put("url", t.url)
                    put("width", t.width.toLong())
                    put("height", t.height.toLong())
                })
            }
        })
        track.trackNr?.let { obj.put("track_nr", it.toLong()) }
        track.plays?.let { obj.put("plays", it.toLong()) }
        if (track.musicVideo) obj.put("music_video", true)
        if (track.video) obj.put("video", true)
        if (track.explicit) obj.put("explicit", true)
        return obj
    }

    fun fromJson(obj: JSONObject): Track? {
        val id = obj.optString("id", "")
        if (id.isBlank()) return null
        val artists = mutableListOf<Link>()
        obj.optJSONArray("artists")?.let { arr ->
            for (i in 0 until arr.length()) {
                val a = arr.optJSONObject(i) ?: continue
                val name = a.optString("name", "")
                val linkId = if (a.has("id") && !a.isNull("id")) a.optString("id").takeIf { it.isNotBlank() } else null
                artists.add(Link(name, linkId))
            }
        }
        val album = obj.optJSONObject("album")?.let { a ->
            Link(a.optString("name", ""), if (a.has("id") && !a.isNull("id")) a.optString("id").takeIf { it.isNotBlank() } else null)
        }
        val thumbs = mutableListOf<Thumb>()
        obj.optJSONArray("thumbs")?.let { arr ->
            for (i in 0 until arr.length()) {
                val t = arr.optJSONObject(i) ?: continue
                val url = t.optString("url", "")
                if (url.isBlank()) continue
                thumbs.add(Thumb(url, t.optInt("width", 0).toUInt(), t.optInt("height", 0).toUInt()))
            }
        }
        val duration = if (obj.has("duration") && !obj.isNull("duration")) obj.optLong("duration", 0).toInt().takeIf { it > 0 }?.toUInt() else null
        val trackNr = if (obj.has("track_nr") && !obj.isNull("track_nr")) obj.optInt("track_nr", 0).toUInt() else null
        val plays = if (obj.has("plays") && !obj.isNull("plays")) obj.optLong("plays", 0).toULong() else null
        return Track(
            id = id,
            title = obj.optString("title", ""),
            artists = artists,
            album = album,
            duration = duration,
            thumbs = thumbs,
            trackNr = trackNr,
            plays = plays,
            musicVideo = obj.optBoolean("music_video", false),
            video = obj.optBoolean("video", false),
            explicit = obj.optBoolean("explicit", false)
        )
    }

    fun listToJson(tracks: List<Track>): String = JSONArray().apply {
        for (t in tracks) put(toJson(t))
    }.toString()

    fun listFromJson(raw: String?): List<Track> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { fromJson(it) } }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
