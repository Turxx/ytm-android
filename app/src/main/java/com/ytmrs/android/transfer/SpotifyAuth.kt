package com.ytmrs.android.transfer

import android.content.Context
import com.ytmrs.android.BuildConfig
import android.content.Intent
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

data class SpotifyPlaylist(val id: String, val name: String, val trackCount: Int, val owner: String)

/**
 * Spotify login with Authorization Code + PKCE (no client secret). Only song
 * names are read; Spotify audio is never downloaded or played.
 *
 * Setup: make an app at developer.spotify.com, add the redirect URI
 * http://127.0.0.1:8765/callback and paste the Client ID in Settings.
 */
object SpotifyAuth {
    private const val PREFS = "ytm_spotify"
    const val REDIRECT_URI = "http://127.0.0.1:8765/callback"
    private const val PORT = 8765

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The saved developer Client ID, or the one built into the app. */
    fun clientId(context: Context): String {
        val saved = prefs(context).getString("client_id", "").orEmpty().trim()
        return saved.ifBlank { BuildConfig.SPOTIFY_CLIENT_ID }
    }

    fun setClientId(context: Context, id: String) {
        prefs(context).edit().putString("client_id", id.trim()).apply()
    }

    fun isLoggedIn(context: Context): Boolean =
        !prefs(context).getString("access", null).isNullOrBlank()

    fun logout(context: Context) {
        prefs(context).edit().remove("access").remove("refresh").apply()
    }

    private fun randomToken(bytes: Int): String {
        val data = ByteArray(bytes)
        SecureRandom().nextBytes(data)
        return Base64.encodeToString(data, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    /** Opens the Spotify login page and catches the loopback redirect. */
    suspend fun login(context: Context): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val clientId = clientId(context)
            if (clientId.isBlank()) error("Add your Spotify Client ID first")
            val verifier = randomToken(48)
            val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray())
            val challenge = Base64.encodeToString(
                digest, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
            )
            val state = randomToken(12)
            val url = "https://accounts.spotify.com/authorize?" +
                "client_id=${enc(clientId)}" +
                "&response_type=code" +
                "&redirect_uri=${enc(REDIRECT_URI)}" +
                "&scope=${enc("playlist-read-private playlist-read-collaborative")}" +
                "&code_challenge_method=S256" +
                "&code_challenge=${enc(challenge)}" +
                "&state=${enc(state)}"
            // Bind the loopback port first so a busy port gives a clear error
            // before the browser opens.
            val listener = ServerSocket()
            try {
                listener.reuseAddress = true
                listener.bind(java.net.InetSocketAddress(InetAddress.getByName("127.0.0.1"), PORT))
            } catch (e: Exception) {
                runCatching { listener.close() }
                error("Spotify login port $PORT is busy. Close other login windows and try again.")
            }
            val code = listener.use { server ->
                server.soTimeout = 180_000
                withContext(Dispatchers.Main) {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try {
                        context.startActivity(intent)
                    } catch (e: Exception) {
                        error("No browser found. Install a browser to log in to Spotify.")
                    }
                }
                val socket = try {
                    server.accept()
                } catch (e: java.net.SocketTimeoutException) {
                    error("Spotify login timed out. Try again.")
                }
                socket.use { s ->
                    val reader = s.getInputStream().bufferedReader()
                    val requestLine = reader.readLine().orEmpty()
                    val target = requestLine.split(" ").getOrNull(1).orEmpty()
                    val uri = Uri.parse("http://127.0.0.1$target")
                    val err = uri.getQueryParameter("error")
                    val gotState = uri.getQueryParameter("state")
                    val gotCode = uri.getQueryParameter("code")
                    val html = if (gotCode != null && err == null) {
                        "<html><body><h3>Spotify connected</h3><p>You can close this tab and return to ytm-android.</p></body></html>"
                    } else {
                        "<html><body><h3>Spotify login failed</h3><p>${err ?: "No code"}</p></body></html>"
                    }
                    val bytes = html.toByteArray()
                    val out = s.getOutputStream()
                    out.write(
                        ("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\n" +
                            "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray()
                    )
                    out.write(bytes)
                    out.flush()
                    if (err != null || gotCode == null) error("Spotify login was cancelled")
                    if (gotState != state) error("Spotify login check failed")
                    gotCode
                }
            }
            val body = FormBody.Builder()
                .add("client_id", clientId)
                .add("grant_type", "authorization_code")
                .add("code", code)
                .add("redirect_uri", REDIRECT_URI)
                .add("code_verifier", verifier)
                .build()
            val req = Request.Builder()
                .url("https://accounts.spotify.com/api/token")
                .post(body)
                .build()
            http.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val msg = runCatching {
                        JSONObject(text).optString("error_description").ifBlank { text.take(140) }
                    }.getOrDefault(text.take(140))
                    error("Spotify login failed: $msg")
                }
                val json = JSONObject(text)
                prefs(context).edit()
                    .putString("access", json.getString("access_token"))
                    .putString("refresh", json.optString("refresh_token", ""))
                    .apply()
            }
        }
    }

    private fun refresh(context: Context): String? {
        val clientId = clientId(context)
        val refresh = prefs(context).getString("refresh", "").orEmpty()
        if (clientId.isBlank() || refresh.isBlank()) return null
        val body = FormBody.Builder()
            .add("client_id", clientId)
            .add("grant_type", "refresh_token")
            .add("refresh_token", refresh)
            .build()
        val req = Request.Builder()
            .url("https://accounts.spotify.com/api/token")
            .post(body)
            .build()
        return runCatching {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val json = JSONObject(resp.body?.string().orEmpty())
                val token = json.getString("access_token")
                prefs(context).edit().putString("access", token).apply()
                val newRefresh = json.optString("refresh_token", "")
                if (newRefresh.isNotBlank()) prefs(context).edit().putString("refresh", newRefresh).apply()
                token
            }
        }.getOrNull()
    }

    private fun apiGet(context: Context, url: String): JSONObject? {
        var token = prefs(context).getString("access", null)
        repeat(2) { attempt ->
            if (token.isNullOrBlank()) token = refresh(context)
            if (token.isNullOrBlank()) return null
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .build()
            http.newCall(req).execute().use { resp ->
                if (resp.code == 401 && attempt == 0) {
                    token = refresh(context)
                    return@use
                }
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val msg = runCatching { JSONObject(text).optJSONObject("error")?.optString("message") }
                        .getOrNull().orEmpty().ifBlank { "HTTP ${resp.code}" }
                    error("Spotify API: $msg")
                }
                return JSONObject(text)
            }
        }
        return null
    }

    suspend fun playlists(context: Context): Result<List<SpotifyPlaylist>> = withContext(Dispatchers.IO) {
        runCatching {
            val json = apiGet(context, "https://api.spotify.com/v1/me/playlists?limit=50")
                ?: error("Spotify login expired. Login again.")
            val arr = json.optJSONArray("items") ?: JSONArray()
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                SpotifyPlaylist(
                    id = o.optString("id"),
                    name = o.optString("name", "Playlist"),
                    trackCount = o.optJSONObject("tracks")?.optInt("total") ?: 0,
                    owner = o.optJSONObject("owner")?.optString("display_name").orEmpty()
                )
            }
        }
    }

    /** Reads the song names of a playlist; Spotify audio is never touched. */
    suspend fun playlistEntries(context: Context, playlistId: String): Result<List<ImportEntry>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val out = mutableListOf<ImportEntry>()
                var url = "https://api.spotify.com/v1/playlists/$playlistId/tracks?limit=100"
                var pages = 0
                while (url.isNotBlank() && pages < 20) {
                    pages++
                    val json = apiGet(context, url) ?: error("Spotify login expired. Login again.")
                    val items = json.optJSONArray("items") ?: break
                    for (i in 0 until items.length()) {
                        val track = items.optJSONObject(i)?.optJSONObject("track") ?: continue
                        val name = track.optString("name").trim()
                        if (name.isBlank()) continue
                        val artists = track.optJSONArray("artists")
                        val artist = (0 until (artists?.length() ?: 0))
                            .mapNotNull { j -> artists?.optJSONObject(j)?.optString("name") }
                            .joinToString(", ")
                        out.add(ImportEntry(name, artist, track.optLong("duration_ms", 0L)))
                    }
                    url = json.optString("next", "")
                }
                out
            }
        }
}
