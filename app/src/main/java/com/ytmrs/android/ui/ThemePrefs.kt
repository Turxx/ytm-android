package com.ytmrs.android.ui

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** The two app looks. Both share the same screens and playback code. */
enum class AppThemeStyle(val label: String) {
    CLASSIC("Classic"),
    GLASS("Glass")
}

private val Context.themeDataStore by preferencesDataStore(name = "theme_settings")

/** Appearance settings for the theme, in their own DataStore. */
object ThemePrefs {
    private val STYLE = stringPreferencesKey("theme_style")
    private val MATCH_COLORS = booleanPreferencesKey("match_album_colors")
    private val REDUCE_TRANSPARENCY = booleanPreferencesKey("reduce_transparency")
    private val THEME_COLOR = longPreferencesKey("theme_color")

    /** Saved theme style. Defaults to Classic. */
    fun styleFlow(context: Context): Flow<AppThemeStyle> =
        context.applicationContext.themeDataStore.data.map { prefs ->
            AppThemeStyle.entries.firstOrNull { it.name == prefs[STYLE] } ?: AppThemeStyle.CLASSIC
        }

    suspend fun setStyle(context: Context, style: AppThemeStyle) {
        context.applicationContext.themeDataStore.edit { it[STYLE] = style.name }
    }

    /** True by default: colors come from the current album art. */
    fun matchColorsFlow(context: Context): Flow<Boolean> =
        context.applicationContext.themeDataStore.data.map { it[MATCH_COLORS] ?: true }

    suspend fun setMatchColors(context: Context, on: Boolean) {
        context.applicationContext.themeDataStore.edit { it[MATCH_COLORS] = on }
    }

    /** User-picked theme colour (ARGB int). Null means album art or the style default. */
    fun themeColorFlow(context: Context): Flow<Int?> =
        context.applicationContext.themeDataStore.data.map { prefs ->
            prefs[THEME_COLOR]?.toInt()
        }

    suspend fun setThemeColor(context: Context, argb: Int?) {
        context.applicationContext.themeDataStore.edit { prefs ->
            if (argb == null) prefs.remove(THEME_COLOR)
            else prefs[THEME_COLOR] = argb.toLong()
        }
    }

    /** Glass only. False by default. */
    fun reduceTransparencyFlow(context: Context): Flow<Boolean> =
        context.applicationContext.themeDataStore.data.map { it[REDUCE_TRANSPARENCY] ?: false }

    suspend fun setReduceTransparency(context: Context, on: Boolean) {
        context.applicationContext.themeDataStore.edit { it[REDUCE_TRANSPARENCY] = on }
    }
}
