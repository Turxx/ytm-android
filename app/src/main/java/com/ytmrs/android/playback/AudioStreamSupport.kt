package com.ytmrs.android.playback

import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import com.ytmrs.android.CoreClient
import com.ytmrs.core.StreamInfo
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt
import kotlin.math.roundToLong

internal data class AudioFormatDetails(
    val codec: String?,
    val bitrateKbps: Int?,
    val estimatedBitrate: Boolean,
    val sampleRateHz: Int?,
    val hls: Boolean
) {
    /** Compact badge text for Now Playing, e.g. "Opus · 137 kbps". */
    fun badge(): String {
        val parts = mutableListOf<String>()
        if (!codec.isNullOrBlank()) parts.add(codec)
        if (bitrateKbps != null && bitrateKbps > 0) {
            val prefix = if (estimatedBitrate) "~" else ""
            parts.add("$prefix$bitrateKbps kbps")
        } else if (sampleRateHz != null && sampleRateHz > 0) {
            parts.add(formatSampleRate(sampleRateHz))
        }
        if (hls && parts.isNotEmpty()) parts.add("HLS")
        return parts.joinToString(" · ")
    }

    /** Full pipeline string for the Audio Output sheet. */
    fun pipelineInfo(): String {
        val parts = mutableListOf<String>()
        if (!codec.isNullOrBlank()) parts.add(codec)
        if (sampleRateHz != null && sampleRateHz > 0) parts.add(formatSampleRate(sampleRateHz))
        if (bitrateKbps != null && bitrateKbps > 0) {
            val prefix = if (estimatedBitrate) "~" else ""
            parts.add("$prefix$bitrateKbps kbps")
        }
        if (hls && parts.isNotEmpty()) parts.add("HLS")
        if (parts.isEmpty()) return ""
        parts.add("16-bit PCM")
        return parts.joinToString(" · ")
    }
}

private fun formatSampleRate(hz: Int): String =
    if (hz % 1000 == 0) "${hz / 1000} kHz" else "%.1f kHz".format(hz / 1000f)

internal object AudioStreamSupport {
    private val clenRegex = Regex("""clen(?:=|%3D)(\d+)""", RegexOption.IGNORE_CASE)
    private val durRegex = Regex("""dur(?:=|%3D)(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE)

    private val hlsClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val probeClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /** Many networks cut googlevideo file URLs off at 1 MiB with HTTP 403. */
    private const val DIRECT_CUTOFF_BYTES = 1L shl 20
    private const val PROBE_BYTES = 64L * 1024L

    /**
     * Checks that a direct googlevideo stream can be read past the 1 MiB cut-off.
     *
     * Songs that stall mid-play do so because the URL is cut off at 1 MiB. One
     * small Range request near the end of the file shows whether the whole file
     * is readable. When the answer is no, playback uses HLS instead so the song
     * never stalls. Network errors are treated as usable, and the normal error
     * fallback still handles them.
     */
    suspend fun directStreamIsComplete(stream: StreamInfo): Boolean {
        if (stream.hls) return true
        val url = stream.url
        if (url.isBlank()) return false
        val size = stream.size.toLong()
        val hasSize = size > 0L
        // Files no larger than the cut-off point cannot stall on it.
        if (hasSize && size <= DIRECT_CUTOFF_BYTES) return true
        val start = if (hasSize) {
            (size - PROBE_BYTES).coerceAtLeast(0L)
        } else {
            // Unknown size: probe just past the cut-off point.
            DIRECT_CUTOFF_BYTES
        }
        val end = start + PROBE_BYTES - 1
        return suspendCancellableCoroutine { cont ->
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", stream.userAgent)
                .header("Accept-Encoding", "identity")
                .header("Range", "bytes=$start-$end")
                .build()
            val call = probeClient.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resume(true)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { resp ->
                        val code = resp.code
                        val ok = code == 200 || code == 206 || (code == 416 && !hasSize)
                        if (cont.isActive) cont.resume(ok)
                    }
                }
            })
        }
    }

    /** Unwraps cause chain to find an HTTP response status code from Media3. */
    @OptIn(UnstableApi::class)
    fun httpResponseCode(error: Throwable?): Int? {
        var cur = error
        var hops = 0
        while (cur != null && hops < 8) {
            if (cur is HttpDataSource.InvalidResponseCodeException) return cur.responseCode
            cur = cur.cause
            hops++
        }
        return null
    }

    /**
     * Resolves a low-bitrate HLS audio playlist (group 233, ~48 kbps HE-AAC)
     * from the HLS master manifest, falling back to group 234 if absent.
     */
    suspend fun resolveDataSaverHls(id: String): StreamInfo {
        val masterInfo = CoreClient.io { videoHls(id) }
        val masterText = fetchText(masterInfo.url, masterInfo.userAgent)
        var pickedItag = 233u
        val playlistUrl = parseHlsAudioGroup(masterText, "233") ?: run {
            pickedItag = 234u
            parseHlsAudioGroup(masterText, "234")
                ?: error("No audio rendition in HLS master manifest")
        }
        val bps = parseHlsBitrateBps(playlistUrl)
        return StreamInfo(
            url = playlistUrl,
            userAgent = masterInfo.userAgent,
            durationMs = masterInfo.durationMs,
            size = 0uL,
            opus = false,
            itag = pickedItag,
            bitrate = bps?.toULong(),
            loudnessDb = null,
            hls = true
        )
    }

    /** Extracts the URI for an audio rendition in [groupId] from an HLS master playlist. */
    fun parseHlsAudioGroup(master: String, groupId: String): String? {
        val groupMarker = "GROUP-ID=\"$groupId\""
        val candidates = master.lineSequence()
            .map { it.trim() }
            .filter { line ->
                line.startsWith("#EXT-X-MEDIA:") &&
                    line.contains("TYPE=AUDIO") &&
                    line.contains(groupMarker) &&
                    line.contains("URI=\"")
            }
            .toList()
        if (candidates.isEmpty()) return null
        val chosen = candidates.firstOrNull { it.contains("original", ignoreCase = true) }
            ?: candidates.firstOrNull { it.contains("DEFAULT=YES") }
            ?: candidates.firstOrNull { it.contains("AUTOSELECT=YES") }
            ?: candidates.first()
        val uriStart = chosen.indexOf("URI=\"")
        if (uriStart < 0) return null
        val valueStart = uriStart + 5
        val valueEnd = chosen.indexOf('"', valueStart)
        if (valueEnd <= valueStart) return null
        return chosen.substring(valueStart, valueEnd)
    }

    /** Reads average bitrate in bps from YouTube HLS URL `sgoap` (`clen` and `dur`). */
    fun parseHlsBitrateBps(url: String): Long? {
        val clen = clenRegex.find(url)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: return null
        val dur = durRegex.find(url)?.groupValues?.getOrNull(1)?.toDoubleOrNull() ?: return null
        if (clen <= 0L || dur <= 0.5) return null
        val bps = ((clen.toDouble() * 8.0) / dur).roundToLong()
        return bps.takeIf { it in 8_000L..10_000_000L }
    }

    /** Combines ExoPlayer [Format] with resolved [StreamInfo] or download metadata. */
    @OptIn(UnstableApi::class)
    fun describeAudio(
        format: Format?,
        stream: StreamInfo?,
        downloadedCodec: String?,
        downloadedBitrateBps: Int?,
        hls: Boolean
    ): AudioFormatDetails {
        val mime = format?.sampleMimeType?.lowercase()
        val codecs = format?.codecs?.lowercase().orEmpty()
        val itag = stream?.itag?.toInt()
        val isHeAac = codecs.contains("mp4a.40.5") || itag == 233 || itag == 139

        val codec = when (mime) {
            "audio/opus" -> "Opus"
            "audio/mp4a-latm" -> if (isHeAac) "HE-AAC" else "AAC"
            "audio/mpeg" -> "MP3"
            "audio/flac" -> "FLAC"
            "audio/vorbis" -> "Vorbis"
            "audio/alac" -> "ALAC"
            "audio/pcm", "audio/raw" -> "PCM"
            "audio/eac3" -> "E-AC3"
            "audio/ac3" -> "AC3"
            else -> {
                val fromMime = mime?.substringAfter('/')?.uppercase()?.takeIf { it.isNotBlank() }
                when {
                    fromMime != null -> fromMime
                    stream?.opus == true -> "Opus"
                    stream != null && isHeAac -> "HE-AAC"
                    stream != null -> "AAC"
                    !downloadedCodec.isNullOrBlank() -> when (downloadedCodec.uppercase()) {
                        "OPUS" -> "Opus"
                        "AAC" -> "AAC"
                        else -> downloadedCodec.uppercase()
                    }
                    else -> null
                }
            }
        }

        val measuredBps: Long? =
            format?.bitrate?.takeIf { it > 0 }?.toLong()
                ?: stream?.bitrate?.toLong()?.takeIf { it > 0L }
                ?: stream?.takeIf { !it.hls && it.size > 0uL && it.durationMs > 0uL }?.let {
                    (it.size.toLong() * 8L * 1000L) / it.durationMs.toLong()
                }
                ?: stream?.takeIf { it.hls }?.url?.let(::parseHlsBitrateBps)
                ?: downloadedBitrateBps?.takeIf { it > 0 }?.toLong()

        val estimatedBps: Long? = if (measuredBps == null && stream?.hls == true) {
            when (itag) {
                233 -> 48_000L
                234 -> 128_000L
                else -> null
            }
        } else {
            null
        }

        val bps = measuredBps ?: estimatedBps
        val kbps = bps?.let { (it / 1000.0).roundToInt().coerceAtLeast(1) }
        val sampleRate = format?.sampleRate?.takeIf { it > 0 }
        return AudioFormatDetails(
            codec = codec,
            bitrateKbps = kbps,
            estimatedBitrate = measuredBps == null && estimatedBps != null,
            sampleRateHz = sampleRate,
            hls = hls || stream?.hls == true
        )
    }

    private suspend fun fetchText(url: String, userAgent: String): String =
        suspendCancellableCoroutine { cont ->
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .build()
            val call = hlsClient.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { resp ->
                        if (!resp.isSuccessful) {
                            if (cont.isActive) {
                                cont.resumeWithException(IOException("HLS manifest returned HTTP ${resp.code}"))
                            }
                            return
                        }
                        val text = resp.body?.string()
                        if (text.isNullOrBlank()) {
                            if (cont.isActive) cont.resumeWithException(IOException("Empty HLS manifest"))
                        } else if (cont.isActive) {
                            cont.resume(text)
                        }
                    }
                }
            })
        }
}
