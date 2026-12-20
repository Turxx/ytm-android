package com.ytmrs.android.playback

import android.content.Context

/** Video quality choices on Now Playing. */
enum class VideoQuality(val label: String, val maxHeight: Int) {
    AUTO("Auto", 0),
    P1080("1080p", 1080),
    P720("720p", 720),
    P480("480p", 480),
    P360("360p", 360),
    SAVER("Data saver", 240)
}

/** Saves the chosen video quality. */
object VideoPrefs {
    private const val PREFS = "ytm_video"
    private const val KEY = "quality"

    fun get(context: Context): VideoQuality {
        val name = prefs(context).getString(KEY, VideoQuality.AUTO.name) ?: VideoQuality.AUTO.name
        return runCatching { VideoQuality.valueOf(name) }.getOrDefault(VideoQuality.AUTO)
    }

    fun set(context: Context, quality: VideoQuality) {
        prefs(context).edit().putString(KEY, quality.name).apply()
    }

    /** Height cap for the core; 0 means the best up to 1080p. */
    fun maxHeight(context: Context): Int = get(context).maxHeight

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
