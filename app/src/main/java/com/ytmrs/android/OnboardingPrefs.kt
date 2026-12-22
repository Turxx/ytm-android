package com.ytmrs.android

import android.content.Context
import com.ytmrs.android.transfer.ImportedPlaylists

/** Remembers whether the first-run welcome screen was answered. */
object OnboardingPrefs {
    private const val PREFS = "ytm_onboarding"
    private const val KEY_DONE = "welcome_done"

    fun isDone(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_DONE, false)

    fun setDone(context: Context, done: Boolean = true) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_DONE, done).apply()
    }

    /** Existing signed-in users and users with imported playlists skip the welcome. */
    fun shouldShow(context: Context): Boolean {
        if (isDone(context)) return false
        if (!AccountStore.load().isNullOrBlank()) return false
        if (ImportedPlaylists.load(context).isNotEmpty()) return false
        return true
    }
}
