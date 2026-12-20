package com.ytmrs.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ytmrs.core.SearchFilter
import com.ytmrs.core.YtmClient
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class AnonymousApiTest {

    @Test
    fun homeAndSearchReturnMusic() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.cacheDir, "core-test-${System.nanoTime()}").apply { mkdirs() }
        val client = YtmClient(dir.absolutePath)
        try {
            val home = client.home(null)
            assertTrue("Home should have shelves", home.shelves.isNotEmpty())
            assertTrue("Home should have mood chips", home.chips.isNotEmpty())

            val songs = client.search("Kandha Shashti Kavacham", SearchFilter.SONGS)
            assertTrue("Search should find songs", songs.tracks.isNotEmpty())
            assertFalse("First song should have a video id", songs.tracks[0].id.isEmpty())

            val suggestions = client.suggestions("Kandha")
            assertTrue("Suggestions should return terms", suggestions.terms.isNotEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }
}
