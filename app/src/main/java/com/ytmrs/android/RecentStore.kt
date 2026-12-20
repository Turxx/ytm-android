package com.ytmrs.android

import android.content.Context
import com.ytmrs.core.Track

/** Recently played songs, kept on the phone for the Home page. */
object RecentStore {
    private const val PREFS = "ytm_recents"
    private const val KEY = "tracks"
    private const val MAX = 24

    fun load(context: Context): List<Track> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return TrackJson.listFromJson(prefs.getString(KEY, null))
    }

    fun record(context: Context, track: Track) {
        if (track.id.isBlank()) return
        val current = load(context).filter { it.id != track.id }
        val next = (listOf(track) + current).take(MAX)
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, TrackJson.listToJson(next)).apply()
    }
}
