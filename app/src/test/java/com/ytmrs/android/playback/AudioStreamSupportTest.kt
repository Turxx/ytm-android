package com.ytmrs.android.playback

import androidx.media3.common.Format
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import com.ytmrs.core.StreamInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import sun.misc.Unsafe
import java.io.IOException

class AudioStreamSupportTest {

    @Test
    fun parsesHlsAudioGroupAndPrefersOriginal() {
        val master = """
            #EXTM3U
            #EXT-X-MEDIA:URI="https://m/233/ar",TYPE=AUDIO,GROUP-ID="233",NAME="Arabic - dubbed",DEFAULT=NO
            #EXT-X-MEDIA:URI="https://m/233/en",TYPE=AUDIO,GROUP-ID="233",NAME="English - original",DEFAULT=NO
            #EXT-X-MEDIA:URI="https://m/234/en",TYPE=AUDIO,GROUP-ID="234",NAME="Default",DEFAULT=YES
        """.trimIndent()
        assertEquals("https://m/233/en", AudioStreamSupport.parseHlsAudioGroup(master, "233"))
        assertEquals("https://m/234/en", AudioStreamSupport.parseHlsAudioGroup(master, "234"))
        assertNull(AudioStreamSupport.parseHlsAudioGroup(master, "251"))
    }

    @Test
    fun parsesBitrateFromYouTubeHlsSgoap() {
        val url = "https://manifest.googlevideo.com/api/manifest/hls_playlist/itag/234/" +
            "sgoap/clen%3D3449447%3Bdur%3D213.089%3Bgir%3Dyes%3Bitag%3D140/playlist/index.m3u8"
        val bps = AudioStreamSupport.parseHlsBitrateBps(url)
        assertEquals(129503L, bps)
        assertNull(AudioStreamSupport.parseHlsBitrateBps("https://example.com/playlist.m3u8"))
    }

    @Test
    fun describesOpusDirectStreamEvenWhenFormatBitrateMissing() {
        val stream = StreamInfo(
            url = "https://rr1.googlevideo.com/videoplayback",
            userAgent = "ua",
            durationMs = 200_000uL,
            size = 4_000_000uL,
            opus = true,
            itag = 251u,
            bitrate = 160_000uL,
            loudnessDb = -2.0f,
            hls = false
        )
        val format = Format.Builder()
            .setSampleMimeType("audio/opus")
            .setSampleRate(48_000)
            .build()
        val details = AudioStreamSupport.describeAudio(format, stream, null, null, hls = false)
        assertEquals("Opus · 160 kbps", details.badge())
        assertEquals("Opus · 48 kHz · 160 kbps · 16-bit PCM", details.pipelineInfo())
    }

    @Test
    fun describesHlsDataSaverWithHeAacAndEstimatedFallback() {
        val stream = StreamInfo(
            url = "https://manifest.googlevideo.com/api/manifest/hls_playlist/itag/233/index.m3u8",
            userAgent = "ua",
            durationMs = 200_000uL,
            size = 0uL,
            opus = false,
            itag = 233u,
            bitrate = null,
            loudnessDb = null,
            hls = true
        )
        val format = Format.Builder()
            .setSampleMimeType("audio/mp4a-latm")
            .setCodecs("mp4a.40.5")
            .setSampleRate(44_100)
            .build()
        val details = AudioStreamSupport.describeAudio(format, stream, null, null, hls = true)
        assertEquals("HE-AAC · ~48 kbps · HLS", details.badge())
        assertEquals("HE-AAC · 44.1 kHz · ~48 kbps · HLS · 16-bit PCM", details.pipelineInfo())
    }

    @Test
    fun describesLocalFlacWithoutBitrate() {
        val format = Format.Builder()
            .setSampleMimeType("audio/flac")
            .setSampleRate(44_100)
            .build()
        val details = AudioStreamSupport.describeAudio(format, null, null, null, hls = false)
        assertEquals("FLAC · 44.1 kHz", details.badge())
        assertEquals("FLAC · 44.1 kHz · 16-bit PCM", details.pipelineInfo())
    }

    @Test
    fun unwrapsNestedHttpResponseCode() {
        val unsafeField = Unsafe::class.java.getDeclaredField("theUnsafe").apply { isAccessible = true }
        val unsafe = unsafeField.get(null) as Unsafe
        val spec = unsafe.allocateInstance(DataSpec::class.java) as DataSpec
        val httpError = HttpDataSource.InvalidResponseCodeException(
            403,
            "Forbidden",
            null,
            emptyMap(),
            spec,
            ByteArray(0)
        )
        val wrapped = IOException("outer", httpError)
        assertEquals(403, AudioStreamSupport.httpResponseCode(wrapped))
        assertNull(AudioStreamSupport.httpResponseCode(IOException("timeout")))
    }
}
