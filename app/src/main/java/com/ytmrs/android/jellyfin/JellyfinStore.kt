package com.ytmrs.android.jellyfin

import android.content.Context
import android.provider.Settings
import com.ytmrs.android.BuildConfig
import com.ytmrs.core.Link
import com.ytmrs.core.Thumb
import com.ytmrs.core.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Small Jellyfin client: server login with username and password, a song list
 * from the user's music libraries and direct audio stream URLs. Songs are
 * played by the same PlaybackManager queue as YouTube Music songs.
 */
object JellyfinStore {
    const val PREFIX = "jellyfin:"
    private const val PREFS = "ytm_jellyfin"
    private const val KEY_SERVER = "server"
    private const val KEY_TOKEN = "token"
    private const val KEY_USER_ID = "user_id"
    private const val KEY_USER_NAME = "user_name"

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isJellyfin(trackId: String): Boolean = trackId.startsWith(PREFIX)

    fun itemId(trackId: String): String = trackId.removePrefix(PREFIX)

    fun serverUrl(context: Context): String =
        prefs(context).getString(KEY_SERVER, "").orEmpty().trim().trimEnd('/')

    fun token(context: Context): String =
        prefs(context).getString(KEY_TOKEN, "").orEmpty()

    fun userId(context: Context): String =
        prefs(context).getString(KEY_USER_ID, "").orEmpty()

    fun userName(context: Context): String =
        prefs(context).getString(KEY_USER_NAME, "").orEmpty()

    fun isLoggedIn(context: Context): Boolean =
        serverUrl(context).isNotBlank() && token(context).isNotBlank() && userId(context).isNotBlank()

    fun logout(context: Context) {
        prefs(context).edit().clear().apply()
    }

    private fun normalizeServer(raw: String): String {
        var value = raw.trim().trimEnd('/')
        if (value.isBlank()) return ""
        if (!value.startsWith("http://", ignoreCase = true) &&
            !value.startsWith("https://", ignoreCase = true)
        ) {
            value = "http://$value"
        }
        return value
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun deviceId(context: Context): String =
        runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "ytm-android"

    private fun authHeader(context: Context): String =
        "MediaBrowser Client=\"ytm-android\", Device=\"Android\", DeviceId=\"${deviceId(context)}\", Version=\"${BuildConfig.VERSION_NAME}\""

    /** Log in with a Jellyfin server URL, username and password. */
    suspend fun login(
        context: Context,
        server: String,
        username: String,
        password: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeServer(server)
            if (base.isBlank()) error("Enter your Jellyfin server address")
            if (username.isBlank()) error("Enter your Jellyfin username")
            val body = JSONObject()
                .put("Username", username.trim())
                .put("Pw", password)
                .toString()
                .toRequestBody("application/json".toMediaType())
            val req = Request.Builder()
                .url("$base/Users/AuthenticateByName")
                .header("X-Emby-Authorization", authHeader(context))
                .header("Accept", "application/json")
                .post(body)
                .build()
            http.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val msg = runCatching { JSONObject(text).optString("error") }.getOrNull()
                        ?.takeIf { it.isNotBlank() }
                    error(
                        when (resp.code) {
                            401 -> "Wrong username or password"
                            else -> "Jellyfin login failed" + (msg?.let { ": $it" } ?: " (HTTP ${resp.code})")
                        }
                    )
                }
                val json = JSONObject(text)
                val access = json.optString("AccessToken")
                val user = json.optJSONObject("User")
                val id = user?.optString("Id").orEmpty()
                if (access.isBlank() || id.isBlank()) error("Jellyfin did not return a login token")
                prefs(context).edit()
                    .putString(KEY_SERVER, base)
                    .putString(KEY_TOKEN, access)
                    .putString(KEY_USER_ID, id)
                    .putString(KEY_USER_NAME, user?.optString("Name").orEmpty().ifBlank { username.trim() })
                    .apply()
            }
        }
    }

    /** Direct audio stream URL for a Jellyfin item. */
    fun streamUrl(context: Context, itemId: String): String? {
        val base = serverUrl(context)
        val token = token(context)
        if (base.isBlank() || token.isBlank() || itemId.isBlank()) return null
        return "$base/Audio/$itemId/stream?static=true&api_key=${enc(token)}"
    }

    /** Cover art URL for a Jellyfin item. */
    fun imageUrl(context: Context, itemId: String): String? {
        val base = serverUrl(context)
        val token = token(context)
        if (base.isBlank() || token.isBlank() || itemId.isBlank()) return null
        return "$base/Items/$itemId/Images/Primary?fillHeight=544&quality=90&api_key=${enc(token)}"
    }

    private fun getJson(context: Context, url: String): JSONObject {
        val req = Request.Builder()
            .url(url)
            .header("X-Emby-Authorization", authHeader(context))
            .header("X-Emby-Token", token(context))
            .header("Accept", "application/json")
            .build()
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val msg = runCatching { JSONObject(text).optString("error") }.getOrNull()
                    ?.takeIf { it.isNotBlank() }
                error("Jellyfin error" + (msg?.let { ": $it" } ?: " (HTTP ${resp.code})"))
            }
            return JSONObject(text)
        }
    }

    /** Songs from all music libraries of the signed-in user. */
    suspend fun songs(context: Context): Result<List<Track>> = withContext(Dispatchers.IO) {
        runCatching {
            if (!isLoggedIn(context)) error("Connect to your Jellyfin server first")
            val base = serverUrl(context)
            val uid = userId(context)
            val out = mutableListOf<Track>()
            var start = 0
            val limit = 200
            var total = Int.MAX_VALUE
            while (start < total && out.size < 600) {
                val url = "$base/Users/${enc(uid)}/Items" +
                    "?Recursive=true&IncludeItemTypes=Audio&Limit=$limit&StartIndex=$start" +
                    "&SortBy=SortName&SortOrder=Ascending&Fields=PrimaryImageAspectRatio" +
                    "&api_key=${enc(token(context))}"
                val json = getJson(context, url)
                val items = json.optJSONArray("Items") ?: break
                total = json.optInt("TotalRecordCount", items.length())
                if (items.length() == 0) break
                for (i in 0 until items.length()) {
                    val o = items.optJSONObject(i) ?: continue
                    toTrack(context, o)?.let { out.add(it) }
                }
                start += items.length()
                if (items.length() < limit) break
            }
            out
        }
    }

    private fun toTrack(context: Context, o: JSONObject): Track? {
        val id = o.optString("Id")
        val name = o.optString("Name").trim()
        if (id.isBlank() || name.isBlank()) return null
        val artists = mutableListOf<Link>()
        val arr = o.optJSONArray("Artists")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val n = arr.optString(i).trim()
                if (n.isNotBlank()) artists.add(Link(n, null))
            }
        }
        if (artists.isEmpty()) {
            val albumArtist = o.optString("AlbumArtist").trim()
            if (albumArtist.isNotBlank()) artists.add(Link(albumArtist, null))
        }
        if (artists.isEmpty()) artists.add(Link("Unknown artist", null))
        val ticks = o.optLong("RunTimeTicks", 0L)
        val seconds = (ticks / 10_000_000L).takeIf { it > 0L }?.toUInt()
        val albumName = o.optString("Album").trim()
        val indexNr = o.optInt("IndexNumber", 0)
        val thumb = imageUrl(context, id)?.let { listOf(Thumb(it, 544u, 544u)) } ?: emptyList()
        return Track(
            id = PREFIX + id,
            title = name,
            artists = artists,
            album = albumName.takeIf { it.isNotBlank() }?.let { Link(it, null) },
            duration = seconds,
            thumbs = thumb,
            trackNr = indexNr.takeIf { it > 0 }?.toUInt(),
            plays = null,
            musicVideo = false,
            video = false,
            explicit = false
        )
    }

    /** Short host name for the settings summary. */
    fun serverLabel(context: Context): String {
        val base = serverUrl(context)
        if (base.isBlank()) return ""
        return base.removePrefix("http://").removePrefix("https://")
    }
}
