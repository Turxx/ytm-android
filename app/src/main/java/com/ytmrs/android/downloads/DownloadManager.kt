package com.ytmrs.android.downloads

import android.content.Context
import android.net.Uri
import android.util.Log
import android.widget.Toast
import com.ytmrs.android.CoreClient
import com.ytmrs.android.TrackJson
import com.ytmrs.android.lyrics.LyricLine
import com.ytmrs.android.lyrics.LyricsCoordinator
import com.ytmrs.android.lyrics.LyricsSource
import com.ytmrs.android.lyrics.SyncKind
import com.ytmrs.core.StreamInfo
import com.ytmrs.core.Track
import com.ytmrs.core.Thumb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.Inet4Address
import java.net.InetAddress
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

private const val CHUNK = 128 * 1024L

/** One song saved on the phone for offline play. */
data class DownloadedTrack(
    val track: Track,
    val file: String,
    val art: String?,
    val codec: String,
    val bitrate: Int,
    val addedAt: Long
) {
    val videoId: String get() = track.id.removePrefix(PREFIX)

    companion object {
        const val PREFIX = "dl:"
    }
}

/**
 * Saves songs to app storage: audio, cover art and lyrics. The Library has a
 * Downloads section that reads this list.
 */
object DownloadManager {
    private const val DIR = "downloads"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _items = MutableStateFlow<List<DownloadedTrack>>(emptyList())
    val items: StateFlow<List<DownloadedTrack>> = _items.asStateFlow()

    private val _progress = MutableStateFlow<Map<String, Int>>(emptyMap())
    val progress: StateFlow<Map<String, Int>> = _progress.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private var loadedFor: Context? = null
    /** googlevideo may refuse IPv6 clients; use IPv4 when it is there. */
    private val ipv4Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val all = Dns.SYSTEM.lookup(hostname)
            val v4 = all.filterIsInstance<Inet4Address>()
            return if (v4.isNotEmpty()) v4 else all
        }
    }
    private val http = OkHttpClient.Builder()
        .dns(ipv4Dns)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    fun init(context: Context) {
        val app = context.applicationContext
        if (loadedFor === app) return
        loadedFor = app
        _items.value = load(app)
    }

    fun trackId(videoId: String): String = DownloadedTrack.PREFIX + videoId

    fun find(context: Context, trackId: String): DownloadedTrack? {
        init(context)
        val id = trackId.removePrefix(DownloadedTrack.PREFIX)
        return _items.value.firstOrNull { it.videoId == id }
    }

    fun isDownloaded(context: Context, trackId: String): Boolean = find(context, trackId) != null

    fun uriFor(context: Context, trackId: String): Uri? {
        val entry = find(context, trackId) ?: return null
        val file = File(entry.file)
        return if (file.exists()) Uri.fromFile(file) else null
    }

    fun download(context: Context, track: Track) {
        val app = context.applicationContext
        init(app)
        val videoId = track.id.removePrefix(DownloadedTrack.PREFIX)
        if (videoId.isBlank()) return
        if (_items.value.any { it.videoId == videoId } || _progress.value.containsKey(videoId)) return
        _progress.value = _progress.value + (videoId to 0)
        _message.value = null
        Log.d("YtmDownload", "start $videoId (${track.title})")
        scope.launch {
            var temp: File? = null
            try {
                val audioDir = File(dir(app), "audio").apply { mkdirs() }
                val tmp = File(audioDir, "$videoId.part")
                temp = tmp
                var ext = "m4a"
                var codec = "AAC"
                var bitrate = 0
                var usedHls = false
                // The file URL is tried first. Some mobile networks make YouTube
                // refuse it after 1 MiB (HTTP 403). Then the HLS audio is used.
                val stream = CoreClient.io { stream(videoId) }
                Log.d("YtmDownload", "stream hls=${stream.hls} opus=${stream.opus} size=${stream.size}")
                try {
                    downloadProgressive(stream, tmp, videoId)
                    ext = if (stream.opus) "webm" else "m4a"
                    codec = if (stream.opus) "OPUS" else "AAC"
                    bitrate = (stream.bitrate ?: 0uL).toInt()
                } catch (e: Exception) {
                    Log.w(
                        "YtmDownload",
                        "progressive failed: ${e.javaClass.simpleName}: ${e.message}; trying HLS"
                    )
                    runCatching { tmp.delete() }
                    val hls = CoreClient.io { streamHls(videoId) }
                    if (!hls.hls) error("No HLS stream for this song")
                    Log.d("YtmDownload", "hls itag=${hls.itag} durationMs=${hls.durationMs}")
                    ext = downloadHls(hls, tmp, videoId)
                    codec = "AAC"
                    bitrate = (hls.bitrate ?: 0uL).toInt()
                    usedHls = true
                }
                val target = File(audioDir, "$videoId.$ext")
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
                temp = null
                _progress.value = _progress.value + (videoId to 88)

                // Cover art.
                var artPath: String? = null
                val artUrl = track.thumbs
                    .maxByOrNull { it.width.toLong() * it.height.toLong() }
                    ?.url
                if (!artUrl.isNullOrBlank()) {
                    val artDir = File(dir(app), "art").apply { mkdirs() }
                    val artFile = File(artDir, "$videoId.jpg")
                    runCatching {
                        val c = (URL(artUrl).openConnection() as HttpURLConnection).apply {
                            connectTimeout = 5000
                            readTimeout = 5000
                        }
                        c.inputStream.use { input -> artFile.outputStream().use { input.copyTo(it) } }
                        c.disconnect()
                        if (artFile.length() > 0) artPath = artFile.absolutePath else artFile.delete()
                    }
                }
                _progress.value = _progress.value + (videoId to 93)

                // Saved lyrics: fetch them now so they work offline later.
                val artist = track.artists.joinToString(", ") { it.name }
                val album = track.album?.name
                val durationMs = (track.duration?.toLong() ?: 0L) * 1000
                val lyrics = LyricsCoordinator.fetchSourceFor(videoId, track.title, artist, album, durationMs)
                if (lyrics != null && !lyrics.isEmpty) saveLyrics(app, videoId, lyrics)
                _progress.value = _progress.value + (videoId to 98)

                val storedTrack = track.copy(
                    id = trackId(videoId),
                    thumbs = if (artPath != null) {
                        listOf(Thumb(Uri.fromFile(File(artPath)).toString(), 512u, 512u))
                    } else {
                        emptyList()
                    }
                )
                val entry = DownloadedTrack(
                    track = storedTrack,
                    file = target.absolutePath,
                    art = artPath,
                    codec = codec,
                    bitrate = bitrate,
                    addedAt = System.currentTimeMillis()
                )
                _items.value = _items.value.filter { it.videoId != videoId } + entry
                save(app)
                _message.value = "Saved \"${track.title}\" to Downloads"
                Log.d("YtmDownload", "done $videoId size=${target.length()} codec=$codec hls=$usedHls art=${artPath != null} lyrics=${lyrics != null}")
                withContext(Dispatchers.Main) {
                    Toast.makeText(app, "Saved to Downloads", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                runCatching { temp?.delete() }
                Log.w("YtmDownload", "failed $videoId: ${e.javaClass.simpleName}: ${e.message}")
                _message.value = "Download failed: ${e.message ?: "unknown error"}"
                withContext(Dispatchers.Main) {
                    Toast.makeText(app, _message.value, Toast.LENGTH_LONG).show()
                }
            } finally {
                _progress.value = _progress.value - videoId
            }
        }
    }

    /**
     * Download a progressive googlevideo file in bounded byte ranges.
     * YouTube refuses requests without a bounded Range header.
     */
    private fun downloadProgressive(stream: StreamInfo, tmp: File, videoId: String) {
        var total = stream.size.toLong().takeIf { it > 0L } ?: -1L
        var start = 0L
        var copied = 0L
        var lastTick = 0L
        tmp.outputStream().use { output ->
            while (true) {
                val end = start + CHUNK - 1
                val request = Request.Builder()
                    .url(stream.url)
                    .header("User-Agent", stream.userAgent)
                    .header("Accept-Encoding", "identity")
                    .header("Range", "bytes=$start-$end")
                    .build()
                val got = http.newCall(request).execute().use { resp ->
                    Log.d("YtmDownload", "HTTP ${resp.code} from=$start host=${resp.request.url.host}")
                    if (resp.code == 416) return@use 0L
                    if (!resp.isSuccessful) {
                        val body = runCatching { resp.body?.string()?.take(200) }.getOrNull()
                        error("Server returned HTTP ${resp.code}${if (body.isNullOrBlank()) "" else ": $body"}")
                    }
                    resp.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                        ?.takeIf { it > 0L }?.let { if (total <= 0L) total = it }
                    val input = resp.body?.byteStream() ?: error("Empty response")
                    var gotInChunk = 0L
                    input.use {
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = it.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            gotInChunk += n
                            copied += n
                            if (total > 0 && copied - lastTick > 256 * 1024) {
                                lastTick = copied
                                val pct = ((copied * 85) / total).toInt().coerceIn(0, 85)
                                _progress.value = _progress.value + (videoId to pct)
                            }
                        }
                    }
                    gotInChunk
                }
                if (got == 0L) break
                start += got
                if (total > 0 && start >= total) break
                if (got < CHUNK) break
            }
        }
        if (copied == 0L) error("The server sent no audio data")
        if (total > 0 && copied < total) error("The server sent only $copied of $total bytes")
    }

    /**
     * Download the HLS audio playlist segments. Returns the file extension:
     * aac for Apple packed audio, ts for MPEG-TS, m4a for fragmented MP4.
     */
    private fun downloadHls(info: StreamInfo, tmp: File, videoId: String): String {
        val ua = info.userAgent
        var playlistUrl: HttpUrl? = null
        val playlistText: String
        http.newCall(
            Request.Builder().url(info.url).header("User-Agent", ua).build()
        ).execute().use { resp ->
            if (!resp.isSuccessful) error("HLS playlist returned HTTP ${resp.code}")
            playlistUrl = resp.request.url
            playlistText = resp.body?.string() ?: error("Empty HLS playlist")
        }
        val base = playlistUrl ?: error("No HLS playlist URL")
        var mapUrl: String? = null
        var encrypted = false
        val segments = ArrayList<String>()
        for (raw in playlistText.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXT-X-MAP:")) {
                playlistAttr(line, "URI")?.let { mapUrl = base.resolve(it)?.toString() }
            } else if (line.startsWith("#EXT-X-KEY:") && !line.contains("METHOD=NONE")) {
                encrypted = true
            } else if (line.startsWith("#EXT-X-BYTERANGE")) {
                error("HLS byte-range segments are not supported")
            } else if (!line.startsWith("#")) {
                val url = base.resolve(line)?.toString() ?: error("Bad HLS segment URL")
                segments.add(url)
            }
        }
        if (encrypted) error("This HLS audio stream is encrypted")
        if (segments.isEmpty()) error("HLS playlist has no audio segments")
        Log.d(
            "YtmDownload",
            "hls playlist segments=${segments.size} host=${base.host} map=${mapUrl != null}"
        )
        var kind = ""
        val ext = tmp.outputStream().use { output ->
            if (mapUrl != null) {
                val mapBytes = fetchHlsPart(mapUrl!!, ua, "init")
                output.write(mapBytes)
                kind = detectHlsKind(mapBytes)
            }
            var done = 0
            for ((i, url) in segments.withIndex()) {
                val data = fetchHlsPart(url, ua, "segment ${i + 1}/${segments.size}")
                if (i == 0 && mapUrl == null) kind = detectHlsKind(data)
                if (kind == "adts") {
                    // Apple packed audio: an ID3 tag, then ADTS AAC frames.
                    val off = id3End(data)
                    output.write(data, off, data.size - off)
                } else {
                    output.write(data)
                }
                done += 1
                val pct = ((done * 85) / segments.size).coerceIn(0, 85)
                _progress.value = _progress.value + (videoId to pct)
            }
            if (done == 0) error("No HLS audio data")
            when (kind) {
                "adts" -> "aac"
                "ts" -> "ts"
                else -> "m4a"
            }
        }
        return ext
    }

    private fun fetchHlsPart(url: String, userAgent: String, label: String): ByteArray {
        http.newCall(
            Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("Accept-Encoding", "identity")
                .build()
        ).execute().use { resp ->
            if (!resp.isSuccessful) error("HLS $label returned HTTP ${resp.code}")
            return resp.body?.bytes() ?: error("Empty HLS $label")
        }
    }

    /** Guess the HLS audio container from the first bytes of a segment. */
    private fun detectHlsKind(data: ByteArray): String = when {
        data.size >= 3 && data[0] == 'I'.code.toByte() &&
            data[1] == 'D'.code.toByte() && data[2] == '3'.code.toByte() -> "adts"
        data.size >= 189 && data[0] == 0x47.toByte() && data[188] == 0x47.toByte() -> "ts"
        else -> "mp4"
    }

    /** End of the ID3 tag at the start of a segment, or 0 when there is none. */
    private fun id3End(data: ByteArray): Int {
        if (data.size < 10 || data[0] != 'I'.code.toByte() ||
            data[1] != 'D'.code.toByte() || data[2] != '3'.code.toByte()
        ) return 0
        val size = ((data[6].toInt() and 0x7F) shl 21) or
            ((data[7].toInt() and 0x7F) shl 14) or
            ((data[8].toInt() and 0x7F) shl 7) or
            (data[9].toInt() and 0x7F)
        val footer = if ((data[5].toInt() and 0x10) != 0) 10 else 0
        return (10 + size + footer).coerceAtMost(data.size)
    }

    /** A quoted attribute value from an HLS tag, e.g. URI="..." in EXT-X-MAP. */
    private fun playlistAttr(tag: String, name: String): String? {
        val marker = "$name=\""
        val at = tag.indexOf(marker)
        if (at < 0) return null
        return tag.substring(at + marker.length).substringBefore('"')
    }

    fun remove(context: Context, videoId: String) {
        val app = context.applicationContext
        init(app)
        val entry = _items.value.firstOrNull { it.videoId == videoId } ?: return
        runCatching { File(entry.file).delete() }
        runCatching { entry.art?.let { File(it).delete() } }
        runCatching { File(lyricsDir(app), "$videoId.json").delete() }
        _items.value = _items.value.filter { it.videoId != videoId }
        save(app)
    }

    /** Lyrics saved when the song was downloaded, if any. */
    fun savedSource(context: Context, videoId: String): LyricsSource? {
        val id = videoId.removePrefix(DownloadedTrack.PREFIX)
        val file = File(lyricsDir(context.applicationContext), "$id.json")
        if (!file.exists()) return null
        return runCatching {
            val obj = JSONObject(file.readText())
            val arr = obj.optJSONArray("lines") ?: JSONArray()
            val lines = (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                LyricLine(
                    timeMs = o.optLong("t", 0L),
                    text = o.optString("x", ""),
                    translation = o.optString("tr", "").takeIf { it.isNotBlank() },
                    romanization = o.optString("ro", "").takeIf { it.isNotBlank() },
                    endMs = o.optLong("e", 0L),
                    instrumental = o.optBoolean("i", false)
                )
            }
            val plain = if (obj.isNull("plain")) null else obj.optString("plain", "")
            val sync = runCatching { SyncKind.valueOf(obj.optString("sync", "LINE")) }.getOrDefault(SyncKind.LINE)
            LyricsSource(
                id = "saved",
                name = "Saved lyrics",
                synced = lines,
                plain = plain,
                priority = 0,
                sync = sync
            )
        }.getOrNull()
    }

    private fun saveLyrics(context: Context, videoId: String, source: LyricsSource) {
        runCatching {
            val arr = JSONArray()
            for (l in source.synced) {
                arr.put(JSONObject().apply {
                    put("t", l.timeMs)
                    put("x", l.text)
                    l.translation?.let { put("tr", it) }
                    l.romanization?.let { put("ro", it) }
                    put("e", l.endMs)
                    put("i", l.instrumental)
                })
            }
            val obj = JSONObject().apply {
                put("lines", arr)
                put("plain", source.plain ?: JSONObject.NULL)
                put("sync", source.sync.name)
            }
            val lyricsDir = lyricsDir(context).apply { mkdirs() }
            File(lyricsDir, "$videoId.json").writeText(obj.toString())
        }
    }

    private fun dir(context: Context) = File(context.applicationContext.filesDir, DIR)
    private fun lyricsDir(context: Context) = File(dir(context), "lyrics")

    private fun load(context: Context): List<DownloadedTrack> {
        val file = File(dir(context), "index.json")
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val track = TrackJson.fromJson(o.optJSONObject("track") ?: return@mapNotNull null)
                    ?: return@mapNotNull null
                val audio = o.optString("file", "")
                if (audio.isBlank() || !File(audio).exists()) return@mapNotNull null
                DownloadedTrack(
                    track = track.copy(id = trackId(track.id.removePrefix(DownloadedTrack.PREFIX))),
                    file = audio,
                    art = o.optString("art", "").takeIf { it.isNotBlank() },
                    codec = o.optString("codec", ""),
                    bitrate = o.optInt("bitrate", 0),
                    addedAt = o.optLong("addedAt", 0L)
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun save(context: Context) {
        runCatching {
            val arr = JSONArray()
            for (d in _items.value) {
                arr.put(JSONObject().apply {
                    put("track", TrackJson.toJson(d.track))
                    put("file", d.file)
                    put("art", d.art ?: "")
                    put("codec", d.codec)
                    put("bitrate", d.bitrate)
                    put("addedAt", d.addedAt)
                })
            }
            File(dir(context).apply { mkdirs() }, "index.json").writeText(arr.toString())
        }
    }
}
