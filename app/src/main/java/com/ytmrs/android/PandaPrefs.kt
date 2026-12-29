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
    private val CAT_COLOR = stringPreferencesKey("cat_color")
    private val POS = stringPreferencesKey("companion_pos")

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

    /** "orange" or "black" for the cat companion. */
    fun catColorFlow(context: Context): Flow<String> =
        context.applicationContext.pandaDataStore.data.map { it[CAT_COLOR] ?: "orange" }

    suspend fun setCatColor(context: Context, value: String) {
        context.applicationContext.pandaDataStore.edit { it[CAT_COLOR] = value }
    }

    /** Saved placed position as "xFraction,yFraction" of the screen, or empty. */
    fun posFlow(context: Context): Flow<String> =
        context.applicationContext.pandaDataStore.data.map { it[POS] ?: "" }

    suspend fun setPos(context: Context, xFraction: Float, yFraction: Float) {
        context.applicationContext.pandaDataStore.edit {
            it[POS] = "${xFraction.coerceIn(0f, 1f)},${yFraction.coerceIn(0f, 1f)}"
        }
    }
}
