package com.ytmrs.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ytmrs.core.SearchFilter
import com.ytmrs.core.YtmClient
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

@RunWith(AndroidJUnit4::class)
class StreamTest {

    @Test
    fun streamResolvesAndServesBytes() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.cacheDir, "core-stream-${System.nanoTime()}").apply { mkdirs() }
        val client = YtmClient(dir.absolutePath)
        try {
            val songs = client.search("Kandha Shashti Kavacham", SearchFilter.SONGS)
            assertTrue("Search should find songs", songs.tracks.isNotEmpty())
            val track = songs.tracks[0]
            assertFalse("Song should have a video id", track.id.isEmpty())

            val stream = client.stream(track.id)
            assertTrue("Stream URL should be https", stream.url.startsWith("https://"))
            assertTrue("Stream should report a duration", stream.durationMs > 0UL)
            assertFalse("Stream should have a user agent", stream.userAgent.isEmpty())

            val conn = (URL(stream.url).openConnection() as HttpURLConnection).apply {
                setRequestProperty("User-Agent", stream.userAgent)
                setRequestProperty("Range", "bytes=0-1023")
                connectTimeout = 15_000
                readTimeout = 15_000
            }
            try {
                val code = conn.responseCode
                assertTrue("Range request should return 200 or 206, got $code", code == 200 || code == 206)
                val buffer = ByteArray(1024)
                val read = conn.inputStream.use { it.read(buffer) }
                assertTrue("Stream should return audio bytes", read > 0)
            } finally {
                conn.disconnect()
            }

            val hls = client.streamHls(track.id)
            assertTrue("HLS flag should be set", hls.hls)
            assertTrue("HLS URL should be a playlist", hls.url.contains(".m3u8"))
        } finally {
            dir.deleteRecursively()
        }
    }
}
