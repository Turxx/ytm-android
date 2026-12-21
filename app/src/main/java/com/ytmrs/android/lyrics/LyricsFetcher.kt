package com.ytmrs.android.lyrics

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** One lyrics source for a song (for example Better Lyrics, LRCLib or NetEase). */
data class LyricsSource(
    val id: String,
    val name: String,
    val synced: List<LyricLine>,
    val plain: String? = null,
    val language: String? = null,
    val priority: Int = 50,
    val sync: SyncKind = if (synced.isNotEmpty()) SyncKind.LINE else SyncKind.UNSYNCED
) {
    val hasSynced: Boolean get() = synced.isNotEmpty()
    val hasWordTiming: Boolean get() = synced.any { it.hasWordTiming }
    val hasTranslation: Boolean get() = synced.any { !it.translation.isNullOrBlank() }
    val isEmpty: Boolean get() = synced.isEmpty() && plain.isNullOrBlank()
    val syncLabel: String
        get() = LyricsProvider.byKey(id)?.syncLabel ?: when {
            hasWordTiming -> "Word"
            hasSynced -> "Line"
            else -> "Plain"
        }
    val displayName: String get() = name
}

/** All lyrics sources found for a song, plus the selected one. */
data class LyricsData(
    val sources: List<LyricsSource>,
    val selected: Int = 0
) {
    val source: LyricsSource? get() = sources.getOrNull(selected) ?: sources.firstOrNull()
    val synced: List<LyricLine> get() = source?.synced ?: emptyList()
    val plain: String? get() = source?.plain
    val hasSynced: Boolean get() = synced.isNotEmpty()
    val isEmpty: Boolean get() = sources.all { it.isEmpty }
}

/**
 * Finds lyrics for a song from every source ytm-rs uses, by the same rules:
 * the Better Lyrics API stream through the public ytm-rs proxy (Better Lyrics
 * TTML, BiniLyrics TTML, QQ Music QRC, KuGou LRC, LRCLib), Unison, LRCLib
 * direct, NetEase Cloud Music (word timing, translation, romanization) and
 * retimed original lyrics for slowed/sped-up edits. Lyrics.ovh is a last
 * plain fallback.
 *
 * Matching follows ytm-rs: `lyrics_names` (music-video tags and "Artist - "
 * removed, first artist), LRCLib within 3 s with synced before plain, NetEase
 * title/artist/length rules with other releases asked for word timing.
 */
class LyricsFetcher(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE)
    private val translationPrefs = context.applicationContext
        .getSharedPreferences(TRANSLATION_PREFS, Context.MODE_PRIVATE)

    fun get(
        videoId: String,
        artist: String,
        title: String,
        durationMs: Long,
        album: String? = null
    ): LyricsData? {
        val key = cacheKey(videoId, artist, title)
        readCache(key)?.let { return it }
        val result = try {
            fetch(videoId, artist, title, durationMs, album)
        } catch (e: Exception) {
            android.util.Log.w("YtmLyrics", "fetch failed: ${e.javaClass.simpleName}: ${e.message}")
            null
        }
        android.util.Log.d(
            "YtmLyrics",
            "fetch \"$title\" / \"$artist\": ${result?.sources?.joinToString { "${it.id}(${it.synced.size})" } ?: "none"}"
        )
        if (result == null || result.isEmpty) return null
        writeCache(key, result)
        return result
    }

    // ------------------------------------------------------------------ fetching

    private fun fetch(
        videoId: String,
        artist: String,
        title: String,
        durationMs: Long,
        album: String?
    ): LyricsData? {
        val durationSec = if (durationMs > 0L) durationMs / 1000 else 0L
        val mainArtist = mainArtist(artist)
        val bare = bareTitle(title, artist)

        data class Found(val kind: String, val sources: List<LyricsSource>)

        val pool = Executors.newFixedThreadPool(5)
        val byKind = HashMap<String, List<LyricsSource>>()
        try {
            val completion = ExecutorCompletionService<Found>(pool)
            val tasks = listOf<Callable<Found>>(
                Callable { Found("stream", fetchStream(videoId, title, artist, durationSec, album)) },
                Callable { Found("unison", fetchUnison(videoId, title, artist, durationSec, album)) },
                Callable { Found("lrclib", fetchLrclib(bare.ifEmpty { cleanTitle(title) }, mainArtist, durationMs)) },
                Callable { Found("netease", fetchNetease(bare.ifEmpty { cleanTitle(title) }.ifEmpty { title }, mainArtist.ifEmpty { cleanArtist(artist) }, durationMs)) },
                Callable { Found("lrcred", fetchLrcRed(bare.ifEmpty { cleanTitle(title) }.ifEmpty { title }, mainArtist.ifEmpty { cleanArtist(artist) }, durationMs)) }
            )
            tasks.forEach { completion.submit(it) }
            val deadline = System.currentTimeMillis() + 9500
            repeat(tasks.size) {
                val remain = deadline - System.currentTimeMillis()
                if (remain <= 0) return@repeat
                val future = completion.poll(remain, TimeUnit.MILLISECONDS) ?: return@repeat
                val value = try {
                    future.get(150, TimeUnit.MILLISECONDS)
                } catch (_: Exception) {
                    null
                }
                if (value != null) byKind[value.kind] = value.sources
            }
        } finally {
            pool.shutdownNow()
        }

        val streamSources = byKind["stream"].orEmpty()
        val combined = mutableListOf<LyricsSource>()
        combined.addAll(streamSources)
        combined.addAll(byKind["unison"].orEmpty())
        // LRCLib direct fills in only when the stream brought none (ytm-rs).
        val streamHasLrclib = streamSources.any {
            it.id == LyricsProvider.LRCLIB_SYNCED.key || it.id == LyricsProvider.LRCLIB_PLAIN.key
        }
        if (!streamHasLrclib) combined.addAll(byKind["lrclib"].orEmpty())
        combined.addAll(byKind["netease"].orEmpty())
        combined.addAll(byKind["lrcred"].orEmpty())

        // One source per provider, in provider priority order.
        val seen = HashMap<String, Int>()
        val deduped = mutableListOf<LyricsSource>()
        for (source in combined.filter { !it.isEmpty }.sortedBy { it.priority }) {
            if (seen[source.id] == null) {
                seen[source.id] = deduped.size
                deduped.add(source)
            }
        }

        // Retimed original lyrics for slowed/sped-up edits, only when nothing is synced.
        if (deduped.none { it.hasSynced } && durationSec > 0) {
            runCatching { fetchRetimed(bare.ifEmpty { cleanTitle(title) }, mainArtist, durationSec) }.getOrNull()?.let { source ->
                if (seen[source.id] == null) {
                    seen[source.id] = deduped.size
                    deduped.add(source)
                }
            }
        }

        if (deduped.none { it.hasSynced || !it.plain.isNullOrBlank() }) {
            runCatching { fetchLyricsOvh(cleanArtist(artist), bare.ifEmpty { cleanTitle(title) }) }.getOrNull()?.let { ovh ->
                if (seen[ovh.id] == null) deduped.add(ovh)
            }
        }
        if (deduped.isEmpty()) return null
        deduped.sortBy { it.priority }
        return LyricsData(sources = deduped, selected = 0)
    }

    /** Source built from a provider definition. */
    private fun source(
        provider: LyricsProvider,
        lines: List<LyricLine>,
        language: String? = null,
        plain: String? = null
    ): LyricsSource = LyricsSource(
        id = provider.key,
        name = provider.displayName,
        synced = if (plain != null) emptyList() else lines,
        plain = plain,
        language = language,
        priority = provider.priority,
        sync = if (plain != null) SyncKind.UNSYNCED else provider.sync
    )

    // ------------------------------------------------------------------ Better Lyrics stream

    private fun fetchStream(
        videoId: String,
        song: String,
        artist: String,
        durationSec: Long,
        album: String?
    ): List<LyricsSource> {
        if (videoId.isBlank()) return emptyList()
        val form = mutableListOf(
            "videoId" to videoId,
            "song" to song,
            "artist" to artist,
            "alwaysFetchMetadata" to "false"
        )
        if (durationSec > 0) form.add("duration" to durationSec.toString())
        if (!album.isNullOrBlank()) form.add("album" to album)
        val body = httpPostForm(PROXY_API + "v2/lyrics", form) ?: return emptyList()
        return parseStream(body, durationSec * 1000)
    }

    private fun parseStream(body: String, durationMs: Long): List<LyricsSource> {
        val out = mutableListOf<LyricsSource>()
        var durMs = durationMs
        var streamTitle = ""
        var streamArtist = ""
        val blocks = body.replace("\r\n", "\n").split("\n\n")
        for (block in blocks) {
            var event = ""
            val data = StringBuilder()
            for (line in block.lines()) {
                when {
                    line.startsWith("event:") -> event = line.substring(6).trim()
                    line.startsWith("data:") -> data.append(line.substring(5).trim())
                }
            }
            val raw = data.toString()
            if (raw.isEmpty() || raw == "[DONE]") continue
            val json = try { JSONObject(raw) } catch (_: Exception) { continue }
            if (event == "metadata") {
                val d = json.opt("duration")
                val seconds = when (d) {
                    is String -> d.toDoubleOrNull()
                    is Number -> d.toDouble()
                    else -> null
                }
                if (seconds != null && seconds > 0) durMs = (seconds * 1000).toLong()
                if (json.optText("song").isNotBlank()) streamTitle = json.optText("song")
                if (json.optText("artist").isNotBlank()) streamArtist = json.optText("artist")
                continue
            }
            if (event == "error") continue
            if (event != "provider" && !json.has("provider")) continue
            val provider = json.optText("provider")
            val results = json.optJSONObject("results") ?: continue
            try {
                out.addAll(parseProvider(provider, results, durMs, streamTitle, streamArtist))
            } catch (e: Exception) {
                android.util.Log.w("YtmLyrics", "provider $provider parse failed: ${e.message}")
            }
        }
        // One source per provider: the last answer wins, as in ytm-rs.
        val byId = LinkedHashMap<String, LyricsSource>()
        for (source in out) byId[source.id] = source
        return byId.values.toList()
    }

    private fun parseProvider(
        provider: String,
        results: JSONObject,
        durMs: Long,
        title: String,
        artist: String
    ): List<LyricsSource> {
        val out = mutableListOf<LyricsSource>()
        when (provider) {
            "lrclib" -> {
                val syncedRaw = results.optText("synced", "")
                val plain = results.optText("plain", "").takeIf { it.isNotBlank() }
                val synced = LrcParser.fillEnds(LrcParser.parse(syncedRaw), durMs)
                if (synced.isNotEmpty()) {
                    out.add(source(LyricsProvider.LRCLIB_SYNCED, synced))
                }
                if (plain != null) {
                    out.add(source(LyricsProvider.LRCLIB_PLAIN, emptyList(), plain = plain))
                }
            }
            "kugou" -> {
                val lrc = unwrapJsonField(results.optText("lyrics", ""), "lyrics") ?: return out
                val lines = LrcParser.fillEnds(LrcParser.parse(lrc), durMs)
                if (lines.isNotEmpty()) out.add(source(LyricsProvider.LEGATO_SYNCED, lines))
            }
            "qq" -> {
                val qrc = unwrapJsonField(results.optText("lyrics", ""), "lyrics")
                    ?: results.optText("lyrics", "")
                val lines = QrcParser.parse(qrc, durMs)
                if (lines.isNotEmpty()) out.add(source(LyricsProvider.PORTATO_RICH, lines))
            }
            "golyrics" -> {
                val raw = results.optText("lyrics", "")
                if (raw.isBlank()) return out
                val ttml = unwrapJsonField(raw, "ttml") ?: raw
                val parsed = TtmlParser.parse(ttml, durMs)
                if (parsed.lines.isNotEmpty()) {
                    val p = if (parsed.wordSynced) LyricsProvider.BLYRICS_RICH else LyricsProvider.BLYRICS_SYNCED
                    out.add(source(p, parsed.lines, parsed.language))
                }
            }
            "binimum" -> {
                val raw = results.optText("lyrics", "")
                if (raw.isBlank()) return out
                val parsed = TtmlParser.parse(raw, durMs)
                val word = when (results.optText("timingType", "")) {
                    "syllable" -> true
                    "line" -> false
                    else -> parsed.wordSynced
                }
                if (parsed.lines.isNotEmpty()) {
                    val p = if (word) LyricsProvider.BINIMUM_RICH else LyricsProvider.BINIMUM_SYNCED
                    out.add(source(p, parsed.lines, parsed.language))
                }
            }
            "unison" -> {
                val raw = results.optText("lyrics", "")
                if (raw.isBlank()) return out
                val format = results.optText("format", "ttml")
                val language = results.optText("language", "").takeIf { it.isNotBlank() }
                val richsync = results.optText("syncType", "") == "richsync"
                when (format) {
                    "lrc" -> {
                        val lines = LrcParser.fillEnds(LrcParser.parse(raw), durMs)
                        if (lines.isNotEmpty()) {
                            out.add(source(if (richsync) LyricsProvider.UNISON_WORD else LyricsProvider.UNISON_SYNCED, lines, language))
                        }
                    }
                    "plain" -> out.add(source(LyricsProvider.UNISON_PLAIN, emptyList(), language, plain = raw))
                    else -> {
                        val parsed = TtmlParser.parse(raw, durMs)
                        if (parsed.lines.isNotEmpty()) {
                            val p = if (parsed.wordSynced) LyricsProvider.UNISON_RICH else LyricsProvider.UNISON_SYNCED
                            out.add(source(p, parsed.lines, parsed.language ?: language))
                        }
                    }
                }
            }
        }
        if (title.isEmpty() && artist.isEmpty()) return out
        return out
    }

    private fun unwrapJsonField(raw: String, field: String): String? {
        if (raw.isBlank()) return null
        val trimmed = raw.trim()
        if (!trimmed.startsWith("{")) return null
        return try {
            JSONObject(trimmed).optText(field).takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    // ------------------------------------------------------------------ Unison

    private fun fetchUnison(
        videoId: String,
        song: String,
        artist: String,
        durationSec: Long,
        album: String?
    ): List<LyricsSource> {
        if (videoId.isBlank() && song.isBlank()) return emptyList()
        val url = buildString {
            append(UNISON_API).append("?v=").append(encode(videoId))
            append("&song=").append(encode(song))
            append("&artist=").append(encode(artist))
            append("&duration=").append(durationSec)
            if (!album.isNullOrBlank()) append("&album=").append(encode(album))
        }
        val body = httpGet(url) ?: return emptyList()
        val json = try { JSONObject(body) } catch (_: Exception) { return emptyList() }
        if (!json.optBoolean("success", true)) return emptyList()
        val data = json.optJSONObject("data") ?: return emptyList()
        val format = data.optText("format", "")
        val text = data.optText("lyrics", "")
        if (text.isBlank()) return emptyList()
        val language = data.optText("language", "").takeIf { it.isNotBlank() }
        val richsync = data.optText("syncType", "") == "richsync"
        val durMs = durationSec * 1000
        return when (format) {
            "ttml" -> {
                val parsed = TtmlParser.parse(text, durMs)
                if (parsed.lines.isEmpty()) emptyList()
                else listOf(
                    source(
                        if (parsed.wordSynced) LyricsProvider.UNISON_RICH else LyricsProvider.UNISON_SYNCED,
                        parsed.lines,
                        parsed.language ?: language
                    )
                )
            }
            "lrc" -> {
                val lines = LrcParser.fillEnds(LrcParser.parse(text), durMs)
                if (lines.isEmpty()) emptyList()
                else listOf(source(if (richsync) LyricsProvider.UNISON_WORD else LyricsProvider.UNISON_SYNCED, lines, language))
            }
            "plain" -> listOf(source(LyricsProvider.UNISON_PLAIN, emptyList(), language, plain = text))
            else -> emptyList()
        }
    }

    // ------------------------------------------------------------------ LRCLib

    /**
     * LRCLib's best match: within 3 s of the song's length, synced lyrics over
     * plain, then the closest length (ytm-rs `from_lrclib`).
     */
    private fun fetchLrclib(track: String, artist: String, durationMs: Long): List<LyricsSource> {
        if (track.isBlank() || artist.isBlank() || durationMs <= 0) return emptyList()
        val url = buildString {
            append(LRCLIB_SEARCH).append("?track_name=").append(encode(track))
            append("&artist_name=").append(encode(artist))
        }
        val body = httpGet(url, mapOf("User-Agent" to USER_AGENT)) ?: return emptyList()
        val hits = try { JSONArray(body) } catch (_: Exception) { return emptyList() }
        var best: JSONObject? = null
        var bestSynced = false
        var bestOffset = Long.MAX_VALUE
        for (i in 0 until hits.length()) {
            val hit = hits.optJSONObject(i) ?: continue
            if (hit.optBoolean("instrumental", false)) continue
            val d = hit.optDouble("duration", 0.0)
            val offset = if (d <= 0.0) Long.MAX_VALUE else kotlin.math.abs((d * 1000).toLong() - durationMs)
            if (offset > 3000) continue
            val hasSynced = hit.optText("syncedLyrics", "").isNotBlank()
            if (hasSynced && !bestSynced) {
                best = hit; bestSynced = true; bestOffset = offset
            } else if (hasSynced == bestSynced && offset < bestOffset) {
                best = hit; bestSynced = hasSynced; bestOffset = offset
            }
        }
        val hit = best ?: return emptyList()
        val out = mutableListOf<LyricsSource>()
        val synced = LrcParser.fillEnds(LrcParser.parse(hit.optText("syncedLyrics", "")), durationMs)
        val plain = hit.optText("plainLyrics", "").takeIf { it.isNotBlank() }
        if (synced.isNotEmpty()) out.add(source(LyricsProvider.LRCLIB_SYNCED, synced))
        if (plain != null) out.add(source(LyricsProvider.LRCLIB_PLAIN, emptyList(), plain = plain))
        return out
    }

    // ------------------------------------------------------------------ lrc.red

    private fun fetchLrcRed(title: String, artist: String, durationMs: Long): List<LyricsSource> {
        if (title.isBlank() || artist.isBlank()) return emptyList()
        val headers = mapOf(
            "User-Agent" to LRCRED_AGENT,
            "X-Client-ID" to LRCRED_AGENT
        )
        val query = "$title $artist"
        val body = httpGet("$LRCRED_BASE/search.json?q=${encode(query)}", headers) ?: return emptyList()
        val hits = try {
            JSONObject(body).optJSONArray("hits")
        } catch (_: Exception) {
            null
        } ?: return emptyList()
        val wantedTitle = lrcRedNorm(title)
        val wantedArtists = artist.split(Regex("\\s*,\\s*|\\s*&\\s*|\\s+feat\\.?\\s+|\\s+ft\\.?\\s+", RegexOption.IGNORE_CASE))
            .map { lrcRedNorm(it) }
            .filter { it.isNotEmpty() }
        if (wantedTitle.isEmpty() || wantedArtists.isEmpty()) return emptyList()

        data class Hit(val isrc: String, val title: String, val artist: String, val delta: Long)
        val matches = mutableListOf<Hit>()
        for (i in 0 until hits.length()) {
            val hit = hits.optJSONObject(i) ?: continue
            val isrc = hit.optText("isrc", "").trim().uppercase(Locale.ROOT)
            if (!ISRC_REGEX.matches(isrc)) continue
            val hitTitle = lrcRedNorm(hit.optText("title", ""))
            val hitArtist = lrcRedNorm(hit.optText("artist", ""))
            if (hitTitle != wantedTitle) continue
            if (wantedArtists.none { it == hitArtist || hitArtist.contains(it) }) continue
            val seconds = hit.optDouble("duration", 0.0)
            val delta = if (seconds > 0.0 && durationMs > 0) {
                kotlin.math.abs((seconds * 1000).toLong() - durationMs)
            } else 0L
            if (durationMs > 0 && seconds > 0.0 && delta > 5000) continue
            matches.add(Hit(isrc, hitTitle, hitArtist, delta))
        }
        val best = matches.minWithOrNull(
            compareBy<Hit>({ it.delta }, { it.isrc })
        ) ?: return emptyList()

        val durMs = durationMs
        val out = mutableListOf<LyricsSource>()
        val ttml = httpGet("$LRCRED_BASE/s/${best.isrc}.ttml", headers)
        if (!ttml.isNullOrBlank()) {
            val parsed = TtmlParser.parse(ttml, durMs)
            if (parsed.lines.isNotEmpty()) {
                val provider = if (parsed.wordSynced) LyricsProvider.LRCRED_RICH else LyricsProvider.LRCRED_SYNCED
                out.add(source(provider, parsed.lines, parsed.language))
            }
        }
        if (out.isEmpty()) {
            val rawLrc = httpGet("$LRCRED_BASE/s/${best.isrc}.lrc", headers)
            if (!rawLrc.isNullOrBlank()) {
                val plainLrc = rawLrc.replace(Regex("<[^>]+>"), "")
                val lines = LrcParser.fillEnds(LrcParser.parse(plainLrc), durMs)
                if (lines.isNotEmpty()) out.add(source(LyricsProvider.LRCRED_SYNCED, lines))
            }
        }
        return out
    }

    private fun lrcRedNorm(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFKC)
            .filter { it.isLetterOrDigit() }
            .lowercase(Locale.ROOT)

    // ------------------------------------------------------------------ retimed original

    private data class SpeedMarker(val original: String, val slowed: Boolean)

    private fun speedMarker(title: String): SpeedMarker? {
        val markers = listOf("slowed down", "slowed", "super slowed", "speed up", "sped up", "nightcore", "daycore", "reverb")
        val bracket = Regex("""[(<\[\{（【「]([^)\]}>）】」]*)[)\]}>）】」]""").findAll(title).firstOrNull()
        if (bracket != null) {
            val inner = bracket.groupValues[1].lowercase()
            if (markers.any { inner.contains(it) }) {
                val original = (title.substring(0, bracket.range.first) + " " + title.substring(bracket.range.last + 1)).trim()
                if (original.isNotBlank()) {
                    return SpeedMarker(
                        original.replace(Regex("\\s+"), " "),
                        inner.contains("slowed") || inner.contains("daycore") || inner.contains("reverb")
                    )
                }
            }
        }
        val dash = Regex("""\s+[-–—]\s+""").find(title)
        if (dash != null) {
            val lead = title.substring(0, dash.range.first).trim()
            val tail = title.substring(dash.range.last + 1).trim()
            val leadLow = lead.lowercase()
            val tailLow = tail.lowercase()
            if (markers.any { tailLow == it || tailLow.contains(it) } && lead.isNotBlank()) {
                return SpeedMarker(lead, tailLow.contains("slowed") || tailLow.contains("daycore") || tailLow.contains("reverb"))
            }
            if (markers.any { leadLow == it || leadLow.contains(it) } && tail.isNotBlank()) {
                return SpeedMarker(tail, leadLow.contains("slowed") || leadLow.contains("daycore") || leadLow.contains("reverb"))
            }
        }
        return null
    }

    private fun fetchRetimed(title: String, artist: String, durationSec: Long): LyricsSource? {
        val marker = speedMarker(title) ?: return null
        if (artist.isBlank()) return null
        val url = buildString {
            append(LRCLIB_SEARCH).append("?track_name=").append(encode(marker.original))
            append("&artist_name=").append(encode(artist))
        }
        val body = httpGet(url, mapOf("User-Agent" to USER_AGENT)) ?: return null
        val hits = try { JSONArray(body) } catch (_: Exception) { return null }
        for (i in 0 until hits.length()) {
            val hit = hits.optJSONObject(i) ?: continue
            if (hit.optBoolean("instrumental", false)) continue
            val hitTitle = hit.optText("trackName", "")
            if (!hitTitle.equals(marker.original, ignoreCase = true)) continue
            val hitArtist = hit.optText("artistName", "")
            if (!hitArtist.equals(artist, ignoreCase = true)) continue
            val length = hit.optDouble("duration", 0.0)
            if (length <= 0.0) continue
            val ratio = durationSec / length
            val inRange = if (marker.slowed) ratio in 1.02..2.0 else ratio in 0.5..0.98
            if (!inRange) continue
            val syncedRaw = hit.optText("syncedLyrics", "")
            val lines = LrcParser.parse(syncedRaw)
            if (lines.isEmpty()) continue
            val scaled = lines.map { line ->
                line.copy(
                    timeMs = (line.timeMs * ratio).toLong(),
                    endMs = if (line.endMs > 0) (line.endMs * ratio).toLong() else 0L,
                    parts = line.parts.map { p ->
                        p.copy(startMs = (p.startMs * ratio).toLong(), durMs = (p.durMs * ratio).toLong())
                    }
                )
            }
            return source(LyricsProvider.ORIGINAL_RETIMED, LrcParser.fillEnds(scaled, (durationSec * 1000)))
        }
        return null
    }

    // ------------------------------------------------------------------ NetEase

    private data class NeteaseHit(
        val shortened: Boolean,
        val aliased: Boolean,
        val delta: Long,
        val id: Long,
        val length: Long,
        val name: String,
        val first: String,
        val credits: List<String>
    )

    private fun fetchNetease(title: String, artist: String, durationMs: Long): List<LyricsSource> {
        if (title.isBlank() || artist.isBlank() || durationMs <= 0) return emptyList()
        val query = listOf(neteaseBase(title) ?: title, artist).filter { it.isNotBlank() }.joinToString(" ")
        val headers = mapOf("Referer" to "https://music.163.com", "User-Agent" to "Mozilla/5.0")
        val searchBody = httpGet("$NETEASE/api/cloudsearch/pc?s=${encode(query)}&type=1&limit=10", headers)
            ?: return emptyList()
        val songs = try {
            JSONObject(searchBody).optJSONObject("result")?.optJSONArray("songs")
        } catch (_: Exception) {
            null
        } ?: return emptyList()

        val ids = neteaseMatches(songs, title, artist, durationMs)
        if (ids.isEmpty()) return emptyList()

        val first = fetchNeteaseLyrics(ids[0], headers) ?: return emptyList()
        var word: List<LyricLine> = first.first
        var synced: List<LyricLine> = first.second
        var plain: String? = first.third

        // If the first release has no word timing, ask up to two other releases for it.
        // Only their word timing is taken; this release's lines and translation stay.
        if (word.isEmpty()) {
            for (otherId in ids.drop(1).take(2)) {
                val other = fetchNeteaseLyrics(otherId, headers) ?: continue
                if (other.first.isNotEmpty()) {
                    word = other.first
                    break
                }
            }
        }

        val out = mutableListOf<LyricsSource>()
        if (word.isNotEmpty()) out.add(source(LyricsProvider.NETEASE_WORD, word))
        if (synced.isNotEmpty()) out.add(source(LyricsProvider.NETEASE_SYNCED, synced))
        if (plain != null && synced.isEmpty()) {
            out.add(source(LyricsProvider.NETEASE_PLAIN, emptyList(), plain = plain))
        }
        return out
    }

    private fun fetchNeteaseLyrics(id: Long, headers: Map<String, String>): Triple<List<LyricLine>, List<LyricLine>, String?>? {
        val body = httpGet("$NETEASE/api/song/lyric/v1?id=$id&lv=-1&tv=-1&rv=-1&yv=-1", headers) ?: return null
        val json = try { JSONObject(body) } catch (_: Exception) { return null }
        return parseNeteaseRelease(json)
    }

    private fun parseNeteaseRelease(json: JSONObject): Triple<List<LyricLine>, List<LyricLine>, String?>? {
        fun field(key: String) = json.optJSONObject(key)?.optText("lyric", "").orEmpty()
        fun extras(key: String): List<LyricLine> =
            LrcParser.parse(cleanNetEaseLrc(field(key))).filter { it.text.isNotBlank() }

        val lrcRaw = cleanNetEaseLrc(field("lrc"))
        val tlyric = extras("tlyric")
        val romalrc = extras("romalrc")
        val ytlrc = extras("ytlrc")
        val yromalrc = extras("yromalrc")

        var synced: List<LyricLine> = LrcParser.parse(lrcRaw)
        synced = synced.filter { !isCreditLine(it.text) && !isNeteaseNotice(it.text) }
        synced = attachExtras(synced, tlyric, roman = false)
        synced = attachExtras(synced, romalrc, roman = true)
        synced = LrcParser.fillEnds(synced, 0)

        var word: List<LyricLine> = QrcParser.parse(field("yrc"), 0)
            .filter { !isCreditLine(it.text) && !isNeteaseNotice(it.text) }
        word = attachExtras(word, ytlrc, roman = false)
        word = attachExtras(word, yromalrc, roman = true)
        if (word.isNotEmpty()) {
            // yrc without ytlrc: take the extras of the lrc line with the same words,
            // in order when both have the same lines, else the nearest within a second.
            val byLine = synced.filter { it.isSung && it.text.isNotBlank() }
            val wordIdx = word.indices.filter { word[it].isSung && word[it].text.isNotBlank() }
            val inOrder = byLine.size == wordIdx.size &&
                byLine.zip(wordIdx).all { (a, wi) -> neteaseNorm(a.text) == neteaseNorm(word[wi].text) }
            val outWord = word.toMutableList()
            for ((k, wi) in wordIdx.withIndex()) {
                val w = outWord[wi]
                val near = if (inOrder) byLine[k] else byLine
                    .filter { neteaseNorm(it.text) == neteaseNorm(w.text) && kotlin.math.abs(it.timeMs - w.timeMs) <= 1000 }
                    .minByOrNull { kotlin.math.abs(it.timeMs - w.timeMs) }
                if (near == null) continue
                outWord[wi] = w.copy(
                    translation = w.translation ?: near.translation,
                    romanization = w.romanization ?: near.romanization
                )
            }
            word = outWord
        }
        word = LrcParser.fillEnds(word, 0)
        val starts = synced.filter { it.isSung }.map { it.timeMs }
        val hasTiming = starts.size >= 2 && starts.any { it != starts[0] } || (starts.size == 1 && starts[0] > 0)
        val plain = if (hasTiming) null else {
            if (synced.isEmpty()) {
                lrcRaw.lines().map { it.trim() }
                    .filter {
                        it.isNotEmpty() && !(it.startsWith("[") && it.endsWith("]")) &&
                            !isCreditLine(it) && !isNeteaseNotice(it)
                    }
                    .joinToString("\n")
            } else {
                synced.map { it.text }.filter { !isCreditLine(it) }.joinToString("\n")
            }.takeIf { it.isNotBlank() }
        }
        return Triple(word, if (hasTiming) synced else emptyList(), plain)
    }

    /** Port of ytm-rs `attach_extras`: nearest sung line within 80 ms, one each. */
    private fun attachExtras(lines: List<LyricLine>, extras: List<LyricLine>, roman: Boolean): List<LyricLine> {
        if (lines.isEmpty() || extras.isEmpty()) return lines
        val out = lines.toMutableList()
        for (e in extras) {
            var best = -1
            var bestDiff = Long.MAX_VALUE
            for ((i, l) in out.withIndex()) {
                if (!l.isSung || l.text.isBlank()) continue
                val diff = kotlin.math.abs(l.timeMs - e.timeMs)
                if (diff <= 80 && diff < bestDiff) {
                    bestDiff = diff
                    best = i
                }
            }
            if (best < 0) continue
            val line = out[best]
            if (line.text.trim() == e.text.trim()) continue
            out[best] = if (roman) {
                if (line.romanization == null) line.copy(romanization = e.text) else line
            } else {
                if (line.translation == null) line.copy(translation = e.text) else line
            }
        }
        return out
    }

    private fun isNeteaseNotice(text: String): Boolean =
        text.contains("纯音乐，请欣赏") || text.contains("版权")

    /** Port of ytm-rs `netease_matches`. */
    private fun neteaseMatches(hits: JSONArray, title: String, artist: String, durationMs: Long): List<Long> {
        val titles = listOf(title, neteaseBase(title)).mapNotNull { it }.map { neteaseNorm(it) }.filter { it.isNotEmpty() }
            .distinct()
        val artistLatin = latin(artist)
        val artistNorm = neteaseNorm(artist)
        if (titles.isEmpty() || artistNorm.isEmpty()) return emptyList()

        data class Candidate(val hit: NeteaseHit, val index: Int)
        val all = mutableListOf<NeteaseHit>()
        val named = mutableListOf<Int>()
        val byLength = mutableListOf<Int>()

        for (i in 0 until hits.length()) {
            val song = hits.optJSONObject(i) ?: continue
            val id = song.optLong("id", 0)
            val length = when {
                song.has("dt") && !song.isNull("dt") -> song.optLong("dt", 0)
                else -> song.optLong("duration", song.optLong("dt", 0))
            }
            if (id <= 0 || length <= 0) continue
            val delta = kotlin.math.abs(length - durationMs)
            if (delta > 4000) continue
            val artistsArr = song.optJSONArray("ar") ?: song.optJSONArray("artists")
            val names = neteaseNames(song)
            if (names.none { it in titles }) continue
            val first = artistsArr?.optJSONObject(0)?.optText("name", "").orEmpty()
            val credits = mutableListOf<String>()
            if (artistsArr != null) {
                for (j in 0 until artistsArr.length()) {
                    artistsArr.optJSONObject(j)?.let { credits.add(neteaseNorm(it.optText("name", ""))) }
                }
            }
            credits.sort()
            val shortened = !names.contains(titles[0])
            val nameNorm = neteaseNorm(song.optText("name", ""))
            val aliased = !titles.contains(nameNorm)
            val hit = NeteaseHit(shortened, aliased, delta, id, length, nameNorm, first, credits)
            var isNamed = false
            if (artistsArr != null) {
                for (j in 0 until artistsArr.length()) {
                    val a = artistsArr.optJSONObject(j) ?: continue
                    if (neteaseNames(a).contains(artistNorm)) {
                        isNamed = true
                        break
                    }
                }
            }
            if (isNamed) {
                named.add(all.size)
            } else if (first.isNotEmpty() && delta <= 1000 && latin(first) != artistLatin) {
                byLength.add(all.size)
            }
            all.add(hit)
        }
        val distinctFirsts = byLength.map { all[it].first }.distinct()
        val picks = if (named.isNotEmpty() || distinctFirsts.size > 1) named else byLength
        if (picks.isEmpty()) return emptyList()
        val best = picks.map { all[it] }.minWithOrNull(
            compareBy<NeteaseHit>({ it.shortened }, { it.aliased }, { it.delta }, { it.id })
        ) ?: return emptyList()
        return all.filter { it.name == best.name && it.credits == best.credits && kotlin.math.abs(it.length - best.length) <= 1000 }
            .sortedWith(compareBy<NeteaseHit>({ it.id != best.id }, { it.delta }, { it.id }))
            .map { it.id }
    }

    private fun neteaseNorm(value: String): String {
        val n = Normalizer.normalize(value, Normalizer.Form.NFKC)
            .filter { it.isLetterOrDigit() }
            .lowercase(Locale.ROOT)
        return n.replace("sloweddown", "slowed").replace("speedup", "spedup")
    }

    private fun neteaseNames(obj: JSONObject): List<String> {
        val out = mutableListOf<String>()
        obj.optText("name").let { if (it.isNotBlank()) out.add(neteaseNorm(it)) }
        for (key in listOf("alia", "alias", "tns", "transNames")) {
            val arr = obj.optJSONArray(key) ?: continue
            for (i in 0 until arr.length()) {
                val v = arr.optText(i, "")
                if (v.isNotBlank()) out.add(neteaseNorm(v))
            }
        }
        return out.filter { it.isNotEmpty() }
    }

    private fun latin(s: String): Boolean =
        s.filter { it.isLetter() }.all { it.code < 0x250 || it.code in 0x1E00..0x1EFF }

    /** Port of ytm-rs `netease_base`: the title before its translation. */
    private fun neteaseBase(title: String): String? {
        val versionWords = listOf(
            "live", "remix", "mix", "edit", "slowed", "sped", "speed", "nightcore", "daycore",
            "reverb", "acoustic", "instrumental", "inst", "version", "ver", "cover", "demo",
            "karaoke", "remaster", "remastered"
        )
        val t = Normalizer.normalize(title, Normalizer.Form.NFKC).trimEnd()
        if (t.isEmpty()) return null
        val (base, extra) = when {
            t.endsWith(")") || t.endsWith("]") -> {
                val open = maxOf(t.lastIndexOf('('), t.lastIndexOf('['))
                if (open <= 0) return null
                t.substring(0, open) to t.substring(open)
            }
            else -> {
                val dash = listOf(" - ", " – ", " — ").map { t.lastIndexOf(it) to it }
                    .filter { it.first > 0 }.maxByOrNull { it.first } ?: return null
                val rest = t.substring(dash.first + dash.second.length)
                if (rest.none { it.isLetter() } || !latin(rest)) return null
                t.substring(0, dash.first) to t.substring(dash.first + dash.second.length)
            }
        }
        val low = extra.lowercase()
        val version = low.split(Regex("[^\\p{L}\\p{N}]+")).any { it in versionWords } ||
            listOf("版", "现场", "現場", "伴奏", "翻唱").any { low.contains(it) }
        if (version) return null
        if (base.none { it.isLetter() } || latin(base)) return null
        val trimmed = base.trimEnd()
        if (trimmed.isEmpty()) return null
        return neteaseBase(trimmed) ?: trimmed
    }

    private fun cleanNetEaseLrc(raw: String): String = raw.lines()
        .filter { !it.trim().startsWith("{") }
        .joinToString("\n")

    private fun isCreditLine(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return true
        if (t.contains("纯音乐，请欣赏") || t.contains("版权")) return true
        val label = t.substringBefore(':').substringBefore('：').lowercase().trim()
        return label in listOf(
            "作词", "作曲", "编曲", "词", "曲", "制作人", "演唱", "原唱",
            "written by", "lyrics by", "composed by", "producer",
            "produced by", "arranged by", "mixing", "mastering"
        )
    }

    // ------------------------------------------------------------------ Lyrics.ovh (extra last fallback)

    private fun fetchLyricsOvh(artist: String, track: String): LyricsSource? {
        if (artist.isBlank() || track.isBlank()) return null
        val url = "https://api.lyrics.ovh/v1/${encodePath(artist)}/${encodePath(track)}"
        val body = httpGet(url) ?: return null
        val text = try {
            JSONObject(body).optText("lyrics", "").trim()
        } catch (_: Exception) {
            return null
        }
        if (text.isBlank()) return null
        return LyricsSource("lyrics-ovh", "Lyrics.ovh", emptyList(), text, priority = 100, sync = SyncKind.UNSYNCED)
    }

    // ------------------------------------------------------------------ translation

    /**
     * Translates [lines] into [target] with the same services ytm-rs uses:
     * Unison's translate endpoint first (translation and romanization), then
     * Google Translate's keyless endpoint for missing translations. Results
     * are cached on the device per song, source and language.
     */
    fun translateLines(
        videoId: String,
        sourceId: String,
        target: String,
        lines: List<String>,
        language: String? = null
    ): List<LineExtras?> {
        if (lines.isEmpty()) return emptyList()
        val key = "${videoId.ifBlank { "track" }}|$sourceId|$target"
        readTranslation(key, lines.size)?.let { return it }

        val unique = LinkedHashMap<String, Int>()
        for ((i, line) in lines.withIndex()) {
            val t = line.trim()
            if (t.isNotEmpty() && !unique.containsKey(t)) unique[t] = i
        }
        if (unique.isEmpty()) return List(lines.size) { null }
        val texts = unique.keys.toList()
        val translations = arrayOfNulls<String>(texts.size)
        val romanizations = arrayOfNulls<String>(texts.size)

        // Unison translate: translation and romanization in one request.
        try {
            val req = JSONObject()
            req.put("lines", JSONArray(texts))
            req.put("to", target)
            val body = httpPostJson(UNISON_TRANSLATE, req.toString(), mapOf("User-Agent" to USER_AGENT))
            if (body != null) {
                val arr = JSONObject(body).optJSONArray("lines")
                if (arr != null && arr.length() == texts.size) {
                    for (i in texts.indices) {
                        val row = arr.optJSONObject(i) ?: continue
                        if (row.optBoolean("needsTranslation", true)) {
                            val t = row.optText("translation", "").trim()
                            if (t.isNotEmpty() && !t.equals(texts[i], ignoreCase = true)) translations[i] = t
                        }
                        val r = row.optText("romanization", "").trim()
                        if (r.isNotEmpty() && !r.equals(texts[i], ignoreCase = true)) romanizations[i] = r
                    }
                }
            }
        } catch (_: Exception) {
            // Google below is the fallback.
        }

        // Google Translate for the rest.
        val missing = texts.indices.filter { translations[it] == null }
            .sortedBy { texts[it].any { c -> c.code > 0x2E80 } == false }
        if (missing.isNotEmpty()) {
            try {
                val results = googleTranslate(missing.map { texts[it] }, target)
                for ((k, textIndex) in missing.withIndex()) {
                    val t = results.getOrNull(k)?.trim()
                    if (!t.isNullOrEmpty() && !t.equals(texts[textIndex], ignoreCase = true)) {
                        translations[textIndex] = t
                    }
                }
            } catch (_: Exception) {
                // Leave lines untranslated.
            }
        }

        // Missing romanization of non-Latin lines: Google's romanization pass.
        val needRoman = texts.indices.filter { romanizations[it] == null && nonLatin(texts[it]) }
        if (needRoman.isNotEmpty()) {
            try {
                val lang = romanizationLanguage(language, needRoman.map { texts[it] })
                val results = googleRomanize(needRoman.map { texts[it] }, lang)
                for ((k, textIndex) in needRoman.withIndex()) {
                    val r = results.getOrNull(k)?.trim()
                    if (!r.isNullOrEmpty() && !r.equals(texts[textIndex], ignoreCase = true)) {
                        romanizations[textIndex] = r
                    }
                }
            } catch (_: Exception) {
                // Leave lines without romanization.
            }
        }

        val out = MutableList<LineExtras?>(lines.size) { null }
        for ((t, idx) in unique) {
            val pos = texts.indexOf(t)
            if (pos >= 0) {
                val tr = translations[pos]
                val ro = romanizations[pos]
                if (tr != null || ro != null) out[idx] = LineExtras(tr, ro)
            }
        }
        if (out.any { it != null }) writeTranslation(key, out)
        return out
    }

    private fun googleTranslate(texts: List<String>, target: String): List<String?> {
        val sep = "\n\n;\n\n"
        val joined = texts.joinToString(sep)
        val endpoints = listOf(
            "https://translate.googleapis.com/translate_a/single" to "gtx",
            "https://clients5.google.com/translate_a/single" to "dict-chrome-ex"
        )
        for ((url, client) in endpoints) {
            val full = "$url?client=$client&sl=auto&tl=${encode(target)}&dt=t"
            val body = httpPostForm(full, listOf("q" to joined)) ?: continue
            val text = try {
                val root = JSONArray(body)
                val parts = root.getJSONArray(0)
                val sb = StringBuilder()
                for (i in 0 until parts.length()) {
                    sb.append(parts.optJSONArray(i)?.optText(0, "").orEmpty())
                }
                sb.toString()
            } catch (_: Exception) {
                continue
            }
            var split = text.split(sep)
            if (split.size != texts.size) {
                val semis = text.split(';').map { it.trim() }.filter { it.isNotEmpty() }
                val newlines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
                split = when {
                    semis.size == texts.size -> semis
                    newlines.size == texts.size -> newlines
                    else -> split
                }
            }
            if (split.size == texts.size) {
                return split.map { it.trim().takeIf { t -> t.isNotEmpty() } }
            }
        }
        return emptyList()
    }

    private fun nonLatin(s: String): Boolean = s.any { c ->
        c.isLetter() && !(c.code in 0..0x024F || c.code in 0x1E00..0x1EFF ||
            c.code in 0x2C60..0x2C7F || c.code in 0xA720..0xA7FF || c.code in 0xFF21..0xFF5A)
    }

    private fun baseLang(s: String): String =
        s.split('-', '_').firstOrNull()?.lowercase(Locale.ROOT).orEmpty()

    /** Port of ytm-rs `romanization_language`: given language, else the most used script. */
    private fun romanizationLanguage(language: String?, lines: List<String>): String {
        if (language != null && ROMANIZATION_LANGUAGES.any { it == baseLang(language) }) return language
        val tally = HashMap<String, Int>()
        for (line in lines) {
            val detected = scriptLanguage(line) ?: continue
            tally[detected] = (tally[detected] ?: 0) + 1
        }
        return tally.maxByOrNull { it.value }?.key ?: "auto"
    }

    private fun scriptLanguage(s: String): String? {
        fun has(vararg ranges: IntRange): Boolean = s.any { c ->
            val v = c.code
            ranges.any { v in it }
        }
        return when {
            has(0x3040..0x309F, 0x30A0..0x30FF, 0x31F0..0x31FF, 0xFF66..0xFF9F) -> "ja"
            has(0xAC00..0xD7AF, 0x1100..0x11FF, 0x3130..0x318F) -> "ko"
            has(0x4E00..0x9FFF, 0x3400..0x4DBF, 0xF900..0xFAFF, 0x20000..0x2A6DF) -> "zh"
            has(0x0400..0x04FF, 0x0500..0x052F) -> "ru"
            has(0x0900..0x097F) -> "hi"
            has(0x0600..0x06FF, 0x0750..0x077F) -> "ar"
            has(0x0E00..0x0E7F) -> "th"
            has(0x0370..0x03FF) -> "el"
            has(0x0590..0x05FF) -> "he"
            has(0x0980..0x09FF) -> "bn"
            has(0x0B80..0x0BFF) -> "ta"
            has(0x0C00..0x0C7F) -> "te"
            has(0x0D00..0x0D7F) -> "ml"
            has(0x0C80..0x0CFF) -> "kn"
            has(0x0A80..0x0AFF) -> "gu"
            has(0x0A00..0x0A7F) -> "pa"
            has(0x0D80..0x0DFF) -> "si"
            has(0x1000..0x109F) -> "my"
            has(0x10A0..0x10FF) -> "ka"
            has(0x1780..0x17FF) -> "km"
            has(0x0E80..0x0EFF) -> "lo"
            else -> null
        }
    }

    /** Google's romanization pass: `tl=<lang>-Latn&dt=t&dt=rm` with a numeric separator. */
    private fun googleRomanize(texts: List<String>, lang: String): List<String?> {
        var sep = "0000"
        while (texts.any { it.contains(sep) }) sep += "0"
        val joined = texts.joinToString(" $sep ")
        val endpoints = listOf(
            "https://translate.googleapis.com/translate_a/single" to "gtx",
            "https://clients5.google.com/translate_a/single" to "dict-chrome-ex"
        )
        for ((url, client) in endpoints) {
            val full = "$url?client=$client&sl=${encode(lang)}&tl=${encode("$lang-Latn")}&dt=t&dt=rm"
            val body = httpPostForm(full, listOf("q" to joined)) ?: continue
            val text = try {
                val root = JSONArray(body)
                val parts = root.getJSONArray(0)
                val sb = StringBuilder()
                for (i in 0 until parts.length()) {
                    val part = parts.optJSONArray(i) ?: continue
                    val seg = when {
                        part.length() > 3 && !part.isNull(3) -> part.optText(3, "")
                        part.length() > 2 && !part.isNull(2) -> part.optText(2, "")
                        else -> ""
                    }
                    sb.append(seg)
                }
                sb.toString()
            } catch (_: Exception) {
                continue
            }
            val split = text.split(sep)
            if (split.size == texts.size) {
                return split.map { it.trim().takeIf { t -> t.isNotEmpty() } }
            }
        }
        return emptyList()
    }

    // ------------------------------------------------------------------ HTTP

    private fun httpGet(url: String, headers: Map<String, String> = emptyMap()): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = 7000
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/json")
                for ((k, v) in headers) setRequestProperty(k, v)
            }
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader().use { it.readText() }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun httpPostForm(url: String, fields: List<Pair<String, String>>): String? {
        val body = fields.joinToString("&") { (k, v) -> "${encode(k)}=${encode(v)}" }
        return httpPost(
            url,
            body,
            mapOf(
                "Content-Type" to "application/x-www-form-urlencoded",
                "Accept" to "application/json, text/event-stream, */*"
            ),
            "POST"
        )
    }

    private fun httpPostJson(url: String, json: String, headers: Map<String, String> = emptyMap()): String? {
        return httpPost(url, json, mapOf("Content-Type" to "application/json") + headers, "POST")
    }

    private fun httpPost(
        url: String,
        body: String,
        headers: Map<String, String>,
        method: String
    ): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                doOutput = true
                connectTimeout = 5000
                readTimeout = 9000
                setRequestProperty("User-Agent", USER_AGENT)
                for ((k, v) in headers) setRequestProperty(k, v)
            }
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader().use { it.readText() }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    // ------------------------------------------------------------------ cache

    private fun readCache(key: String): LyricsData? {
        val raw = prefs.getString(key, null) ?: return null
        return try {
            val obj = JSONObject(raw)
            val arr = obj.optJSONArray("src") ?: return null
            val sources = mutableListOf<LyricsSource>()
            for (i in 0 until arr.length()) {
                val s = arr.optJSONObject(i) ?: continue
                val id = s.optText("id")
                val name = s.optText("name")
                val synced = mutableListOf<LyricLine>()
                val syncedArr = s.optJSONArray("s") ?: JSONArray()
                for (j in 0 until syncedArr.length()) {
                    val item = syncedArr.optJSONArray(j) ?: continue
                    val parts = mutableListOf<LyricPart>()
                    val partsArr = if (item.length() > 5 && !item.isNull(5)) item.optJSONArray(5) else null
                    if (partsArr != null) {
                        for (k in 0 until partsArr.length()) {
                            val p = partsArr.optJSONArray(k) ?: continue
                            parts.add(
                                LyricPart(
                                    startMs = p.optLong(0),
                                    durMs = p.optLong(1),
                                    text = p.optText(2),
                                    bg = p.optInt(3, 0) == 1
                                )
                            )
                        }
                    }
                    synced.add(
                        LyricLine(
                            timeMs = item.optLong(0),
                            text = item.optText(1),
                            translation = if (item.length() > 2 && !item.isNull(2)) item.optText(2) else null,
                            romanization = if (item.length() > 3 && !item.isNull(3)) item.optText(3) else null,
                            endMs = if (item.length() > 4) item.optLong(4) else 0L,
                            parts = parts,
                            instrumental = item.length() > 6 && item.optInt(6, 0) == 1
                        )
                    )
                }
                val plain = if (s.has("p") && !s.isNull("p")) s.optText("p") else null
                val language = if (s.has("l") && !s.isNull("l")) s.optText("l") else null
                val priority = s.optInt("pr", 50)
                val syncName = s.optText("sy", "")
                val sync = SyncKind.values().firstOrNull { it.name == syncName } ?: run {
                    val provider = LyricsProvider.byKey(id)
                    when {
                        provider != null -> provider.sync
                        plain != null -> SyncKind.UNSYNCED
                        synced.any { it.hasWordTiming } -> SyncKind.WORD
                        else -> SyncKind.LINE
                    }
                }
                if (id.isNotBlank()) {
                    sources.add(LyricsSource(id, name, synced, plain, language, priority, sync))
                }
            }
            val data = LyricsData(sources.sortedBy { it.priority }, obj.optInt("sel", 0))
            data.takeIf { !it.isEmpty }
        } catch (_: Exception) {
            null
        }
    }

    private fun writeCache(key: String, data: LyricsData) {
        try {
            if (prefs.all.size > 100) prefs.edit().clear().apply()
            val sourcesArr = JSONArray()
            for (source in data.sources) {
                val s = JSONObject()
                s.put("id", source.id)
                s.put("name", source.name)
                s.put("pr", source.priority)
                s.put("sy", source.sync.name)
                source.language?.let { s.put("l", it) }
                source.plain?.let { s.put("p", it) }
                val linesArr = JSONArray()
                for (line in source.synced) {
                    val row = JSONArray()
                    row.put(line.timeMs)
                    row.put(line.text)
                    row.put(line.translation ?: JSONObject.NULL)
                    row.put(line.romanization ?: JSONObject.NULL)
                    row.put(line.endMs)
                    val partsArr = JSONArray()
                    for (part in line.parts) {
                        partsArr.put(
                            JSONArray()
                                .put(part.startMs)
                                .put(part.durMs)
                                .put(part.text)
                                .put(if (part.bg) 1 else 0)
                        )
                    }
                    row.put(partsArr)
                    row.put(if (line.instrumental) 1 else 0)
                    linesArr.put(row)
                }
                s.put("s", linesArr)
                sourcesArr.put(s)
            }
            val obj = JSONObject()
            obj.put("src", sourcesArr)
            obj.put("sel", data.selected)
            prefs.edit().putString(key, obj.toString()).apply()
        } catch (_: Exception) {
            // The cache is only a speed-up.
        }
    }

    private fun readTranslation(key: String, size: Int): List<LineExtras?>? {
        val raw = translationPrefs.getString(key, null) ?: return null
        return try {
            val arr = JSONArray(raw)
            if (arr.length() != size) return null
            List(size) { i ->
                when {
                    arr.isNull(i) -> null
                    arr.opt(i) is JSONArray -> {
                        val row = arr.optJSONArray(i)!!
                        val tr = if (row.isNull(0)) null else row.optText(0).takeIf { it.isNotBlank() }
                        val ro = if (row.length() <= 1 || row.isNull(1)) null else row.optText(1).takeIf { it.isNotBlank() }
                        if (tr == null && ro == null) null else LineExtras(tr, ro)
                    }
                    else -> {
                        val t = arr.optText(i).takeIf { it.isNotBlank() }
                        if (t == null) null else LineExtras(t, null)
                    }
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun writeTranslation(key: String, values: List<LineExtras?>) {
        try {
            if (translationPrefs.all.size > 80) translationPrefs.edit().clear().apply()
            val arr = JSONArray()
            for (v in values) {
                if (v == null) arr.put(JSONObject.NULL)
                else arr.put(
                    JSONArray()
                        .put(v.translation ?: JSONObject.NULL)
                        .put(v.romanization ?: JSONObject.NULL)
                )
            }
            translationPrefs.edit().putString(key, arr.toString()).apply()
        } catch (_: Exception) {
            // Ignore cache writes.
        }
    }

    private fun cacheKey(videoId: String, artist: String, title: String): String =
        if (videoId.isNotBlank()) "v:$videoId"
        else "${artist.trim().lowercase()}|${title.trim().lowercase()}"

    companion object {
        const val CACHE_PREFS = "ytm_lyrics_cache_v3"
        const val TRANSLATION_PREFS = "ytm_lyrics_translations_v2"
        private const val PROXY_API = "https://ytm-rs-lyrics.grapedjuice.workers.dev/"
        private const val UNISON_API = "https://unison.betterlyrics.org/lyrics"
        private const val UNISON_TRANSLATE = "https://unison.betterlyrics.org/translate"
        private const val LRCLIB_SEARCH = "https://lrclib.net/api/search"
        private const val LRCRED_BASE = "https://lrc.red"
        private const val LRCRED_AGENT = "ytm-android/1.6.0 (https://github.com/Turxx/ytm-android)"
        private val ISRC_REGEX = Regex("^[A-Z]{2}[A-Z0-9]{3}[0-9]{7}$")
        private const val NETEASE = "https://music.163.com"
        private const val USER_AGENT = "ytm-rs/android-0.2.0 (ytm-android)"

        private val ROMANIZATION_LANGUAGES = listOf(
            "ja", "ko", "zh", "ru", "hi", "ar", "th", "el", "he", "bn", "ta", "te", "ml",
            "kn", "gu", "pa", "si", "my", "ka", "km", "lo", "uk", "bg", "sr", "fa", "ur"
        )

        private val VIDEO_WORDS = setOf(
            "official", "video", "music", "lyric", "lyrics", "lyrical", "audio", "visualizer",
            "visualiser", "hd", "4k", "hq", "mv", "clip", "videoclip", "officiel", "full",
            "song", "with"
        )
        private val TRAILING = listOf(
            "official music video", "official lyric video", "official video", "official audio",
            "official visualizer", "music video", "lyric video", "lyrical video", "video song",
            "full video"
        )

        private fun words(s: String): String = s.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

        /** Port of ytm-rs `song_title`: without what marks it as a music video. */
        fun videoCleanTitle(title: String): String {
            var t = title.split(" | ").firstOrNull() ?: title
            val out = StringBuilder()
            var rest = t
            while (true) {
                val open = rest.indexOfFirst { it == '(' || it == '[' }
                if (open < 0) break
                val close = if (rest[open] == '(') ')' else ']'
                val end = rest.indexOf(close, open + 1)
                if (end < 0) break
                val inner = rest.substring(open + 1, end)
                out.append(rest.substring(0, open))
                val ws = words(inner).split(' ').filter { it.isNotEmpty() }
                if (ws.isEmpty() || !ws.all { it in VIDEO_WORDS }) {
                    out.append(rest.substring(open, end + 1))
                }
                rest = rest.substring(end + 1)
            }
            out.append(rest)
            t = out.toString().trim()
            while (true) {
                val lower = t.lowercase(Locale.ROOT)
                val hit = TRAILING.firstOrNull { lower.endsWith(it) && t.length > it.length } ?: break
                val cut = t.substring(0, t.length - hit.length).trimEnd { c -> c.isWhitespace() || "-–|:\"'".contains(c) }
                if (cut.isEmpty()) break
                t = cut
            }
            return t
        }

        /** Port of ytm-rs `lyrics_names`: bare title and first artist. */
        fun bareTitle(title: String, artist: String): String {
            var t = videoCleanTitle(title)
            val sep = " - "
            val idx = t.indexOf(sep)
            if (idx > 0) {
                val lead = words(t.substring(0, idx))
                val rest = t.substring(idx + sep.length).trim()
                val artistWords = artist.split(',').map { words(it) }.filter { it.isNotEmpty() }
                if (rest.isNotEmpty() && artistWords.any { it == lead }) t = rest
            }
            val s = t.trimEnd()
            if (s.endsWith(")") || s.endsWith("]")) {
                val open = maxOf(s.lastIndexOf('('), s.lastIndexOf('['))
                if (open > 0) {
                    val inner = s.substring(open + 1, s.length - 1).lowercase(Locale.ROOT)
                    if (inner.startsWith("feat") || inner.startsWith("ft.") || inner.startsWith("ft ")) {
                        return s.substring(0, open).trimEnd()
                    }
                }
            }
            return s
        }

        /** First artist name, as ytm-rs uses `artists.first().name`. */
        fun mainArtist(artist: String): String = artist.trim()

        fun cleanTitle(title: String): String = title
            .replace(
                Regex("""\s*[\[(](?:feat\.?|ft\.?|with|remaster(?:ed)?|official.*|lyric.*|audio|video|explicit|deluxe.*)[^)\]]*[\])]""", RegexOption.IGNORE_CASE),
                ""
            )
            .replace(Regex("""\s*-\s*(?:remaster(?:ed)?|live|radio edit|single version|acoustic).*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+"""), " ")
            .trim()

        fun cleanArtist(artist: String): String = artist
            .split(Regex("""\s*(?:,|&|\bfeat\.?|\bft\.?)\s*|\s+x\s+""", RegexOption.IGNORE_CASE))
            .firstOrNull()
            ?.trim()
            .orEmpty()
            .ifEmpty { artist }

        private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
        private fun encodePath(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    }
}

// Android's JSONObject.optString returns the literal text "null" for a JSON
// null. Treat it as missing so "null" never shows as lyrics, translation or
// romanization.
private fun JSONObject.optText(name: String, fallback: String = ""): String {
    if (isNull(name)) return fallback
    val v = optString(name, fallback)
    return if (v == "null") fallback else v
}

private fun JSONArray.optText(index: Int, fallback: String = ""): String {
    if (isNull(index)) return fallback
    val v = optString(index, fallback)
    return if (v == "null") fallback else v
}
