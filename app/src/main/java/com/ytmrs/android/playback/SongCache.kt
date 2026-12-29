package com.ytmrs.android.playback

import android.content.Context
import android.util.Log
import com.ytmrs.android.CoreClient
import com.ytmrs.core.StreamInfo
import com.ytmrs.core.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Saves full songs to app storage so they play without internet.
 *
 * The player downloads the current song and the next songs in the queue in
 * the background. Cached songs play from the file, so they never stall on a
 * slow or dropped connection. Old songs are removed when the cache reaches
 * [LIMIT_BYTES].
 */
object SongCache {
    const val LIMIT_BYTES: Long = 400L * 1024 * 1024
    private const val DIR = "song_cache"
    private const val INDEX = "index.json"
    private const val RANGE = 256 * 1024L
    private const val TAG = "YtmCache"

    data class Entry(
        val id: String,
        val file: String,
        val codec: String,
        val bitrate: Int,
        val quality: String,
        val size: Long,
        val lastUsed: Long
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<String, Job>()
    private val entries = HashMap<String, Entry>()
    private var loadedFor: Context? = null

    /** googlevideo may refuse IPv6 clients; use IPv4 when it is there. */
    private val ipv4Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val all = Dns.SYSTEM.lookup(hostname)
            val v4 = all.filterIsInstance<Inet4Address>()
            return if (v4.isNotEmpty()) v4 else all
        }
    }

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(ipv4Dns)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    @Synchronized
    fun init(context: Context) {
        val app = context.applicationContext
        if (loadedFor === app) return
        loadedFor = app
        entries.clear()
        val file = File(dir(app), INDEX)
        if (!file.exists()) return
        runCatching {
            val arr = JSONArray(file.readText())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val audio = o.optString("file", "")
                if (audio.isBlank() || !File(audio).exists()) continue
                val entry = Entry(
                    id = o.optString("id", ""),
                    file = audio,
                    codec = o.optString("codec", "AAC"),
                    bitrate = o.optInt("bitrate", 0),
                    quality = o.optString("quality", AudioQuality.AUTO.name),
                    size = o.optLong("size", 0L),
                    lastUsed = o.optLong("lastUsed", 0L)
                )
                if (entry.id.isNotBlank()) entries[entry.id] = entry
            }
        }
    }

    /** Returns a cached file for [id]. When [allowOther] is true, any quality is accepted. */
    @Synchronized
    fun playableFile(
        context: Context,
        id: String,
        quality: AudioQuality,
        allowOther: Boolean = false
    ): File? {
        init(context)
        val e = entries[id] ?: return null
        if (!allowOther && e.quality != quality.name) return null
        val file = File(e.file)
        if (!file.exists() || file.length() <= 0L) {
            entries.remove(id)
            return null
        }
        entries[id] = e.copy(lastUsed = System.currentTimeMillis())
        saveIndex(context)
        return file
    }

    @Synchronized
    fun find(context: Context, id: String): Entry? {
        init(context)
        return entries[id]
    }

    /**
     * Starts a background download of [track] for the chosen [quality].
     * Does nothing when the song is cached or already downloading.
     */
    fun ensure(context: Context, track: Track, quality: AudioQuality) {
        val app = context.applicationContext
        init(app)
        val id = track.id
        if (id.isBlank()) return
        if (hasFresh(context, id, quality)) return
        if (jobs[id]?.isActive == true) return
        val job = scope.launch {
            try {
                download(app, track, quality)
            } catch (e: Exception) {
                Log.w(TAG, "cache failed $id: ${e.javaClass.simpleName}: ${e.message}")
            } finally {
                jobs.remove(id)
            }
        }
        jobs[id] = job
    }

    @Synchronized
    private fun hasFresh(context: Context, id: String, quality: AudioQuality): Boolean {
        val e = entries[id] ?: return false
        if (e.quality != quality.name) return false
        val file = File(e.file)
        return file.exists() && file.length() > 0L
    }

    private suspend fun download(context: Context, track: Track, quality: AudioQuality) {
        val id = track.id
        val cacheDir = File(dir(context), "audio").apply { mkdirs() }
        val tmp = File(cacheDir, "$id.part")
        val order = when (quality) {
            AudioQuality.HIGH -> listOf("hls", "direct")
            AudioQuality.DATA_SAVER -> listOf("saver", "hls", "direct")
            else -> listOf("direct", "hls")
        }
        var lastError: Exception? = null
        for (kind in order) {
            try {
                val info = when (kind) {
                    "hls" -> CoreClient.io { streamHls(id) }
                    "saver" -> AudioStreamSupport.resolveDataSaverHls(id)
                    else -> CoreClient.io { stream(id) }
                }
                val ext: String
                val codec: String
                if (info.hls) {
                    ext = downloadHls(info, tmp)
                    codec = if (info.itag == 233u) "HE-AAC" else "AAC"
                } else {
                    downloadProgressive(info, tmp)
                    ext = if (info.opus) "webm" else "m4a"
                    codec = if (info.opus) "OPUS" else "AAC"
                }
                val target = File(cacheDir, "$id.$ext")
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
                val entry = Entry(
                    id = id,
                    file = target.absolutePath,
                    codec = codec,
                    bitrate = (info.bitrate ?: 0uL).toInt(),
                    quality = quality.name,
                    size = target.length(),
                    lastUsed = System.currentTimeMillis()
                )
                synchronized(this) {
                    entries[id]?.let { old -> if (old.file != entry.file) runCatching { File(old.file).delete() } }
                    entries[id] = entry
                    trimLocked(context)
                    saveIndex(context)
                }
                Log.d(TAG, "cached $id kind=$kind quality=${quality.name} size=${entry.size} codec=$codec")
                return
            } catch (e: Exception) {
                lastError = e
                runCatching { tmp.delete() }
                Log.d(TAG, "cache $id kind=$kind failed: ${e.message}")
            }
        }
        throw lastError ?: IllegalStateException("Could not cache song")
    }

    /** Download a progressive googlevideo file in bounded byte ranges. */
    private fun downloadProgressive(stream: StreamInfo, out: File) {
        var total = stream.size.toLong().takeIf { it > 0L } ?: -1L
        var start = 0L
        var copied = 0L
        out.outputStream().use { output ->
            while (true) {
                val end = start + RANGE - 1
                val request = Request.Builder()
                    .url(stream.url)
                    .header("User-Agent", stream.userAgent)
                    .header("Accept-Encoding", "identity")
                    .header("Range", "bytes=$start-$end")
                    .build()
                val got = http.newCall(request).execute().use { resp ->
                    if (resp.code == 416) return@use 0L
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    resp.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                        ?.takeIf { it > 0L }?.let { if (total <= 0L) total = it }
                    val input = resp.body?.byteStream() ?: error("Empty response")
                    var n = 0L
                    input.use {
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val r = it.read(buf)
                            if (r <= 0) break
                            output.write(buf, 0, r)
                            n += r
                            copied += r
                        }
                    }
                    n
                }
                if (got == 0L) break
                start += got
                if (total > 0 && start >= total) break
                if (got < RANGE) break
            }
        }
        if (copied == 0L) error("The server sent no audio data")
        if (total > 0 && copied < total) error("Incomplete audio ($copied of $total bytes)")
    }

    /** Download the HLS audio playlist segments. Returns the file extension. */
    private fun downloadHls(info: StreamInfo, tmp: File): String {
        val ua = info.userAgent
        var playlistUrl: HttpUrl? = null
        val playlistText: String
        http.newCall(
            Request.Builder().url(info.url).header("User-Agent", ua).build()
        ).execute().use { resp ->
            if (!resp.isSuccessful) error("HLS playlist HTTP ${resp.code}")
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
                segments.add(base.resolve(line)?.toString() ?: error("Bad HLS segment URL"))
            }
        }
        if (encrypted) error("This HLS audio stream is encrypted")
        if (segments.isEmpty()) error("HLS playlist has no audio segments")
        var kind = ""
        return tmp.outputStream().use { output ->
            if (mapUrl != null) {
                val mapBytes = fetchHlsPart(mapUrl!!, ua)
                output.write(mapBytes)
                kind = detectHlsKind(mapBytes)
            }
            for ((i, url) in segments.withIndex()) {
                val data = fetchHlsPart(url, ua)
                if (i == 0 && mapUrl == null) kind = detectHlsKind(data)
                if (kind == "adts") {
                    val off = id3End(data)
                    output.write(data, off, data.size - off)
                } else {
                    output.write(data)
                }
            }
            when (kind) {
                "adts" -> "aac"
                "ts" -> "ts"
                else -> "m4a"
            }
        }
    }

    private fun fetchHlsPart(url: String, userAgent: String): ByteArray {
        http.newCall(
            Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("Accept-Encoding", "identity")
                .build()
        ).execute().use { resp ->
            if (!resp.isSuccessful) error("HLS part HTTP ${resp.code}")
            return resp.body?.bytes() ?: error("Empty HLS part")
        }
    }

    private fun detectHlsKind(data: ByteArray): String = when {
        data.size >= 3 && data[0] == 'I'.code.toByte() &&
            data[1] == 'D'.code.toByte() && data[2] == '3'.code.toByte() -> "adts"
        data.size >= 189 && data[0] == 0x47.toByte() && data[188] == 0x47.toByte() -> "ts"
        else -> "mp4"
    }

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

    private fun playlistAttr(tag: String, name: String): String? {
        val marker = "$name=\""
        val at = tag.indexOf(marker)
        if (at < 0) return null
        return tag.substring(at + marker.length).substringBefore('"')
    }

    /** Removes the least recently used songs until the cache fits the limit. */
    private fun trimLocked(context: Context) {
        val active = jobs.keys
        var total = entries.values.sumOf { e ->
            File(e.file).takeIf { it.exists() }?.length() ?: 0L
        }
        if (total <= LIMIT_BYTES) return
        val oldest = entries.values.sortedBy { it.lastUsed }
        for (e in oldest) {
            if (total <= LIMIT_BYTES) break
            if (jobs[e.id]?.isActive == true) continue
            val file = File(e.file)
            val len = if (file.exists()) file.length() else 0L
            if (runCatching { file.delete() }.getOrDefault(false) || !file.exists()) {
                entries.remove(e.id)
                total -= len
            }
        }
    }

    /** Removes all cached songs. */
    @Synchronized
    fun clear(context: Context) {
        val app = context.applicationContext
        init(app)
        entries.clear()
        runCatching { File(dir(app), "audio").deleteRecursively() }
        saveIndex(app)
    }

    private fun saveIndex(context: Context) {
        runCatching {
            val arr = JSONArray()
            for (e in entries.values) {
                arr.put(JSONObject().apply {
                    put("id", e.id)
                    put("file", e.file)
                    put("codec", e.codec)
                    put("bitrate", e.bitrate)
                    put("quality", e.quality)
                    put("size", e.size)
                    put("lastUsed", e.lastUsed)
                })
            }
            File(dir(context).apply { mkdirs() }, INDEX).writeText(arr.toString())
        }
    }

    private fun dir(context: Context) = File(context.applicationContext.filesDir, DIR)
}
