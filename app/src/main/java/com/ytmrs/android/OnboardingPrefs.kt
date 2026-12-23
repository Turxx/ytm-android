package com.ytmrs.android

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import com.ytmrs.android.transfer.ImportedPlaylists
import kotlinx.coroutines.flow.first

private val Context.onboardingDataStore by preferencesDataStore(name = "ytm_onboarding_ds")

/** Remembers whether the first-run onboarding was answered. */
object OnboardingPrefs {
    private const val LEGACY_PREFS = "ytm_onboarding"
    private const val LEGACY_KEY = "welcome_done"
    private val KEY_DONE = booleanPreferencesKey("welcome_done")

    suspend fun isDone(context: Context): Boolean {
        val ctx = context.applicationContext
        if (ctx.onboardingDataStore.data.first()[KEY_DONE] == true) return true
        val legacy = ctx.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)
            .getBoolean(LEGACY_KEY, false)
        if (legacy) {
            ctx.onboardingDataStore.edit { it[KEY_DONE] = true }
            return true
        }
        return false
    }

    suspend fun setDone(context: Context, done: Boolean = true) {
        context.applicationContext.onboardingDataStore.edit { it[KEY_DONE] = done }
    }

    /** Existing signed-in users and users with imported playlists skip onboarding. */
    suspend fun shouldShow(context: Context): Boolean {
        if (isDone(context)) return false
        if (!AccountStore.load().isNullOrBlank()) {
            setDone(context)
            return false
        }
        if (ImportedPlaylists.load(context).isNotEmpty()) {
            setDone(context)
            return false
        }
        return true
    }
}
