package com.ytmrs.android.playback

import android.content.Context

/** Audio streaming quality presets shown in Playback settings and Now Playing. */
enum class AudioQuality(val label: String, val summary: String) {
    AUTO("Auto", "Best direct stream first, HLS fallback"),
    HIGHEST("Highest", "Always try best direct stream (Opus / 256 kbps)"),
    HIGH("High", "Reliable HLS audio (AAC)"),
    DATA_SAVER("Data saver", "Low bitrate HLS audio (~48 kbps) to save data")
}

/** Saves the chosen audio streaming quality. */
object AudioPrefs {
    private const val PREFS = "ytm_audio"
    private const val KEY = "quality"
    private const val HEADPHONE_BOOST = "headphone_boost"
    private const val PRELOAD = "preload_offline"

    fun get(context: Context): AudioQuality {
        val name = prefs(context).getString(KEY, AudioQuality.AUTO.name) ?: AudioQuality.AUTO.name
        return runCatching { AudioQuality.valueOf(name) }.getOrDefault(AudioQuality.AUTO)
    }

    fun set(context: Context, quality: AudioQuality) {
        prefs(context).edit().putString(KEY, quality.name).apply()
    }

    /** Keep the best stream and precise output while headphones are connected. */
    fun headphoneBoost(context: Context): Boolean =
        prefs(context).getBoolean(HEADPHONE_BOOST, true)

    fun setHeadphoneBoost(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(HEADPHONE_BOOST, on).apply()
    }

    /** Cache songs on the phone and preload the next songs for offline play. */
    fun preloadEnabled(context: Context): Boolean =
        prefs(context).getBoolean(PRELOAD, true)

    fun setPreloadEnabled(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(PRELOAD, on).apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
