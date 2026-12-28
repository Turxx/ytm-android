package com.ytmrs.android

import android.content.Context
import com.ytmrs.android.local.HistoryDb
import com.ytmrs.android.playback.Autoplay
import com.ytmrs.core.Shelf
import com.ytmrs.core.ShelfKind
import com.ytmrs.core.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Personal song suggestions for the Home page. Uses the last played song as
 * the seed and runs the same engine as the companion and autoplay: similar
 * artists and songs, listening history, skips, language and artist variety,
 * and a no-repeat memory so refreshes give new songs.
 */
object HomeSuggestions {
    suspend fun load(context: Context, limit: Int = 10): Shelf? {
        val app = context.applicationContext
        val seed = seedTrack(app) ?: return null
        val picks = runCatching {
            Autoplay.suggest(app, seed, emptyList(), limit)
        }.getOrDefault(emptyList())
        if (picks.isEmpty()) return null
        val name = seed.title.trim().take(32).let {
            if (seed.title.trim().length > 32) "$it…" else it
        }
        return Shelf(
            title = "Suggested for you",
            strapline = "Because you played $name",
            strapThumb = null,
            speedDial = false,
            kind = ShelfKind.Songs(picks, 0u, false)
        )
    }

    private suspend fun seedTrack(context: Context): Track? {
        RecentStore.load(context).firstOrNull()?.let { return it }
        val rows = withContext(Dispatchers.IO) {
            runCatching { HistoryDb.get(context).dao().recentRows(1) }.getOrDefault(emptyList())
        }
        val json = rows.firstOrNull()?.trackJson ?: return null
        return runCatching { TrackJson.fromJson(JSONObject(json)) }.getOrNull()
    }
}
