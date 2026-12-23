package com.ytmrs.android.transfer

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.browser.customtabs.CustomTabsIntent
import com.ytmrs.android.BuildConfig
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
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class SpotifyPlaylist(val id: String, val name: String, val trackCount: Int, val owner: String)

/**
 * Spotify login with Authorization Code + PKCE (no client secret), opened in
 * a Chrome Custom Tab. Only song names are read; Spotify audio is never
 * downloaded or played.
 *
 * Refresh and access tokens are encrypted with an Android Keystore key.
 * Imported playlists live in a separate file and are never removed by logout
 * or by an invalid_grant reconnect request.
 */
object SpotifyAuth {
    private const val PREFS = "ytm_spotify"
    private const val KEY_CLIENT_ID = "client_id"
    private const val KEY_RECONNECT = "reconnect"
    private const val KEY_ACCESS = "access"
    private const val KEY_REFRESH = "refresh"
    private const val KEYSTORE_ALIAS = "ytm_spotify_tokens"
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
        val saved = prefs(context).getString(KEY_CLIENT_ID, "").orEmpty().trim()
        return saved.ifBlank { BuildConfig.SPOTIFY_CLIENT_ID }
    }

    fun setClientId(context: Context, id: String) {
        prefs(context).edit().putString(KEY_CLIENT_ID, id.trim()).apply()
    }

    fun needsReconnect(context: Context): Boolean =
        prefs(context).getBoolean(KEY_RECONNECT, false)

    fun isLoggedIn(context: Context): Boolean =
        !needsReconnect(context) &&
            (!getSecret(context, KEY_ACCESS).isNullOrBlank() || !getSecret(context, KEY_REFRESH).isNullOrBlank())

    /** Removes only Spotify tokens. Imported playlists stay on the phone. */
    fun logout(context: Context) {
        putSecret(context, KEY_ACCESS, null)
        putSecret(context, KEY_REFRESH, null)
        prefs(context).edit()
            .remove(KEY_RECONNECT)
            .remove("access")
            .remove("refresh")
            .remove("access_iv").remove("access_data")
            .remove("refresh_iv").remove("refresh_data")
            .apply()
    }

    private fun markReconnect(context: Context) {
        prefs(context).edit().putBoolean(KEY_RECONNECT, true).apply()
    }

    private fun clearReconnect(context: Context) {
        prefs(context).edit().putBoolean(KEY_RECONNECT, false).apply()
    }

    private fun randomToken(bytes: Int): String {
        val data = ByteArray(bytes)
        SecureRandom().nextBytes(data)
        return Base64.encodeToString(data, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    /** Opens the Spotify login page in a Chrome Custom Tab and catches the loopback redirect. */
    suspend fun login(context: Context): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val clientId = clientId(context)
            if (clientId.isBlank()) {
                error("Spotify is not configured in this build. Add SPOTIFY_CLIENT_ID to local.properties.")
            }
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
                    val custom = CustomTabsIntent.Builder()
                        .setShowTitle(true)
                        .build()
                        .intent
                    custom.data = Uri.parse(url)
                    if (context !is Activity) custom.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try {
                        context.startActivity(custom)
                    } catch (e: Exception) {
                        try {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        } catch (e2: Exception) {
                            error("No browser found. Install a browser to log in to Spotify.")
                        }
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
                val access = json.getString("access_token")
                val refresh = json.optString("refresh_token", "")
                putSecret(context, KEY_ACCESS, access)
                putSecret(context, KEY_REFRESH, refresh)
                clearReconnect(context)
            }
        }
    }

    /**
     * Refresh the access token and rotate the refresh token when Spotify sends
     * a new one. invalid_grant means Spotify rejected the refresh token: mark
     * the account for reconnect, but keep the stored tokens and saved playlists.
     */
    private fun refresh(context: Context): String? {
        val clientId = clientId(context)
        val refresh = getSecret(context, KEY_REFRESH)
        if (clientId.isBlank() || refresh.isNullOrBlank()) return null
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
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val error = runCatching { JSONObject(text).optString("error") }.getOrDefault("")
                    if (resp.code == 400 || error == "invalid_grant" || text.contains("invalid_grant")) {
                        markReconnect(context)
                    }
                    return null
                }
                val json = JSONObject(text)
                val token = json.getString("access_token")
                val newRefresh = json.optString("refresh_token", "")
                putSecret(context, KEY_ACCESS, token)
                if (newRefresh.isNotBlank()) putSecret(context, KEY_REFRESH, newRefresh)
                token
            }
        }.getOrNull()
    }

    private fun apiGet(context: Context, url: String): JSONObject? {
        if (needsReconnect(context)) error("Reconnect Spotify")
        var token = getSecret(context, KEY_ACCESS)
        repeat(2) { attempt ->
            if (token.isNullOrBlank()) token = refresh(context)
            if (needsReconnect(context)) error("Reconnect Spotify")
            if (token.isNullOrBlank()) {
                error("Could not reach Spotify. Check your connection and try again.")
            }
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
                    if (text.contains("invalid_grant")) {
                        markReconnect(context)
                        error("Reconnect Spotify")
                    }
                    val msg = runCatching { JSONObject(text).optJSONObject("error")?.optString("message") }
                        .getOrNull().orEmpty().ifBlank { "HTTP ${resp.code}" }
                    error("Spotify API: $msg")
                }
                return JSONObject(text)
            }
        }
        error("Reconnect Spotify")
    }

    suspend fun playlists(context: Context): Result<List<SpotifyPlaylist>> = withContext(Dispatchers.IO) {
        runCatching {
            if (needsReconnect(context)) error("Reconnect Spotify")
            val json = apiGet(context, "https://api.spotify.com/v1/me/playlists?limit=50")
                ?: error("Could not reach Spotify. Check your connection and try again.")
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
                if (needsReconnect(context)) error("Reconnect Spotify")
                val out = mutableListOf<ImportEntry>()
                var url = "https://api.spotify.com/v1/playlists/$playlistId/tracks?limit=100"
                var pages = 0
                while (url.isNotBlank() && pages < 20) {
                    pages++
                    val json = apiGet(context, url)
                        ?: error("Could not reach Spotify. Check your connection and try again.")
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

    // ---- Android Keystore encryption for access and refresh tokens ----

    @Synchronized
    private fun putSecret(context: Context, name: String, value: String?) {
        val p = prefs(context)
        if (value.isNullOrBlank()) {
            p.edit()
                .remove(name)
                .remove("${name}_iv")
                .remove("${name}_data")
                .apply()
            return
        }
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val iv = cipher.iv
            val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
            p.edit()
                .putString("${name}_iv", Base64.encodeToString(iv, Base64.NO_WRAP))
                .putString("${name}_data", Base64.encodeToString(encrypted, Base64.NO_WRAP))
                .remove(name)
                .apply()
        } catch (_: Exception) {
            // Keep whatever encrypted token already exists.
        }
    }

    @Synchronized
    private fun getSecret(context: Context, name: String): String? {
        val p = prefs(context)
        val legacy = p.getString(name, null)
        if (!legacy.isNullOrBlank()) {
            putSecret(context, name, legacy)
            return legacy
        }
        val iv = p.getString("${name}_iv", null)
        val data = p.getString("${name}_data", null)
        if (iv == null || data == null) return null
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                key(),
                GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP))
            )
            String(cipher.doFinal(Base64.decode(data, Base64.NO_WRAP)), Charsets.UTF_8)
        } catch (_: Exception) {
            p.edit().remove("${name}_iv").remove("${name}_data").apply()
            null
        }
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEYSTORE_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }
}
