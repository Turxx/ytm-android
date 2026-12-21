package com.ytmrs.android

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.pandaDataStore by preferencesDataStore(name = "panda_settings")

/** Companion settings saved with DataStore. */
object PandaPrefs {
    private val SHOW = booleanPreferencesKey("show_panda")
    private val COMPANION = stringPreferencesKey("companion")

    fun showFlow(context: Context): Flow<Boolean> =
        context.applicationContext.pandaDataStore.data.map { it[SHOW] ?: true }

    suspend fun setShow(context: Context, on: Boolean) {
        context.applicationContext.pandaDataStore.edit { it[SHOW] = on }
    }

    /** "panda" (floating panda) or "prax" (classic Prax companion). */
    fun companionFlow(context: Context): Flow<String> =
        context.applicationContext.pandaDataStore.data.map { it[COMPANION] ?: "panda" }

    suspend fun setCompanion(context: Context, value: String) {
        context.applicationContext.pandaDataStore.edit { it[COMPANION] = value }
    }
}
