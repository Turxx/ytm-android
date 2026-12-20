package com.ytmrs.android.playback

import android.content.Context
import com.ytmrs.android.TrackJson
import com.ytmrs.core.Track

/** Saves the queue and playhead so playback can continue after the process dies. */
object PlaybackStore {
    private const val PREFS = "ytm_playback_state"

    data class Saved(
        val queue: List<Track>,
        val index: Int,
        val positionMs: Long,
        val shuffle: Boolean,
        val repeat: String
    )

    fun load(context: Context): Saved? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val queue = TrackJson.listFromJson(prefs.getString("queue", null))
        if (queue.isEmpty()) return null
        val index = prefs.getInt("index", 0).coerceIn(0, queue.lastIndex)
        return Saved(
            queue = queue,
            index = index,
            positionMs = prefs.getLong("position", 0L).coerceAtLeast(0L),
            shuffle = prefs.getBoolean("shuffle", false),
            repeat = prefs.getString("repeat", "OFF") ?: "OFF"
        )
    }

    fun save(
        context: Context,
        queue: List<Track>,
        index: Int,
        positionMs: Long,
        shuffle: Boolean,
        repeat: String
    ) {
        if (queue.isEmpty() || index !in queue.indices) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit()
            .putString("queue", TrackJson.listToJson(queue))
            .putInt("index", index)
            .putLong("position", positionMs.coerceAtLeast(0L))
            .putBoolean("shuffle", shuffle)
            .putString("repeat", repeat)
            .apply()
    }

    fun clear(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().clear().apply()
    }
}
