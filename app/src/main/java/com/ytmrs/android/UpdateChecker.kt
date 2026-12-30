package com.ytmrs.android

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import com.ytmrs.android.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

/**
 * Checks GitHub releases for a newer version of the app, downloads the new APK
 * inside the app with a progress value, and launches the system installer so
 * the app updates in place (user data is kept).
 */
object UpdateChecker {
    private const val TAG = "YtmUpdate"
    private const val API_URL = "https://api.github.com/repos/Turxx/ytm-android/releases/latest"
    private const val RELEASES_LATEST = "https://github.com/Turxx/ytm-android/releases/latest"
    private const val DOWNLOAD_BASE = "https://github.com/Turxx/ytm-android/releases/download"
    private const val LATEST_APK = "https://github.com/Turxx/ytm-android/releases/latest/download/ytm-android.apk"
    private const val ATOM_URL = "https://github.com/Turxx/ytm-android/releases.atom"
    private const val ASSET_NAME = "ytm-android.apk"
    private const val TIMEOUT_SEC = 15L

    data class UpdateInfo(
        val version: String,
        val downloadUrl: String,
        val releaseNotes: String
    )

    sealed class DownloadState {
        object Idle : DownloadState()
        data class Downloading(val progress: Float) : DownloadState() // -1 means unknown
        data class Ready(val file: File) : DownloadState()
        data class Error(val message: String) : DownloadState()
    }

    /** Result of one update check, with separate up-to-date and error states. */
    sealed class CheckStatus {
        object UpToDate : CheckStatus()
        data class Available(val info: UpdateInfo) : CheckStatus()
        data class Error(val message: String) : CheckStatus()
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(TIMEOUT_SEC, TimeUnit.SECONDS)
        .readTimeout(TIMEOUT_SEC, TimeUnit.SECONDS)
        .build()

    /** Does not follow redirects, so the latest release tag can be read from Location. */
    private val redirectClient = OkHttpClient.Builder()
        .connectTimeout(TIMEOUT_SEC, TimeUnit.SECONDS)
        .readTimeout(TIMEOUT_SEC, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _downloadState = MutableStateFlow<DownloadState>(DownloadState.Idle)
    val downloadState: StateFlow<DownloadState> = _downloadState.asStateFlow()

    private var waitingInstallPermission = false

    /**
     * Returns an [UpdateInfo] when a newer release exists, or null when the app
     * is up to date or the check failed.
     */
    suspend fun check(): UpdateInfo? =
        (checkStatus() as? CheckStatus.Available)?.info

    /** Checks GitHub releases and returns available, up to date or error. */
    suspend fun checkStatus(): CheckStatus = withContext(Dispatchers.IO) {
        // The GitHub API allows only 60 calls per hour per IP address, and many
        // mobile networks share one address. Read the latest tag from the
        // release page redirect first; use the API only as a fallback.
        val pageResult = runCatching { checkViaReleasePage() }.getOrNull()
        if (pageResult is CheckStatus.Available || pageResult is CheckStatus.UpToDate) {
            return@withContext pageResult
        }
        val apiResult = runCatching { checkViaApi() }.getOrNull()
        if (apiResult is CheckStatus.Available || apiResult is CheckStatus.UpToDate) {
            return@withContext apiResult
        }
        (apiResult as? CheckStatus.Error)?.let { return@withContext it }
        pageResult as? CheckStatus.Error ?: CheckStatus.Error("Could not check for updates")
    }

    /** Latest release tag from the redirect of the releases/latest page. */
    private fun checkViaReleasePage(): CheckStatus {
        val request = Request.Builder()
            .url(RELEASES_LATEST)
            .header("User-Agent", "ytm-android/${BuildConfig.VERSION_NAME}")
            .build()
        redirectClient.newCall(request).execute().use { resp ->
            val location = resp.header("Location")
            if (location.isNullOrBlank()) {
                return CheckStatus.Error("Could not check for updates (HTTP ${resp.code})")
            }
            val marker = "/releases/tag/"
            val at = location.indexOf(marker)
            if (at < 0) return CheckStatus.Error("No release version was found")
            val rawTag = URLDecoder.decode(
                location.substring(at + marker.length).substringBefore('?'),
                "UTF-8"
            ).trim()
            if (rawTag.isEmpty()) return CheckStatus.Error("No release version was found")
            val tag = rawTag.removePrefix("v").removePrefix("V")
            val current = BuildConfig.VERSION_NAME.trim()
            if (!isNewer(tag, current)) return CheckStatus.UpToDate
            val notes = runCatching { fetchChangelog(rawTag) }.getOrNull().orEmpty()
            return CheckStatus.Available(
                UpdateInfo(
                    version = tag,
                    downloadUrl = "$DOWNLOAD_BASE/$rawTag/$ASSET_NAME",
                    releaseNotes = notes.ifBlank { "See the release page on GitHub for what is new." }
                )
            )
        }
    }

    /**
     * Release notes for [rawTag] from the releases Atom feed. The feed has no
     * API rate limit, so the update dialog can show a real changelog.
     */
    private fun fetchChangelog(rawTag: String): String? {
        val request = Request.Builder()
            .url(ATOM_URL)
            .header("User-Agent", "ytm-android/${BuildConfig.VERSION_NAME}")
            .build()
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val xml = resp.body?.string() ?: return null
            val marker = "/releases/tag/$rawTag\""
            val entryStart = xml.indexOf(marker).let { if (it < 0) -1 else xml.lastIndexOf("<entry>", it) }
            if (entryStart < 0) return null
            val entryEnd = xml.indexOf("</entry>", entryStart).let { if (it < 0) xml.length else it }
            val entry = xml.substring(entryStart, entryEnd)
            val match = Regex("<content type=\"html\">([\\s\\S]*?)</content>").find(entry) ?: return null
            val escaped = match.groupValues[1]
                .replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&")
            val text = (if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                android.text.Html.fromHtml(escaped, android.text.Html.FROM_HTML_MODE_LEGACY)
            } else {
                @Suppress("DEPRECATION")
                android.text.Html.fromHtml(escaped)
            }).toString().trim()
            return text.take(1500)
        }
    }

    /** Fallback: read the latest release from the GitHub API. */
    private fun checkViaApi(): CheckStatus {
        return try {
            val request = Request.Builder()
                .url(API_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "ytm-android/${BuildConfig.VERSION_NAME}")
                .build()
            val response = client.newCall(request).execute()
            response.use { resp ->
                if (!resp.isSuccessful) {
                    Log.w(TAG, "update check failed: HTTP ${resp.code}")
                    if (resp.code == 403 || resp.code == 429) {
                        return CheckStatus.Error("GitHub is busy right now. Try again later.")
                    }
                    return CheckStatus.Error("Could not check for updates (HTTP ${resp.code})")
                }
                val body = resp.body?.string()
                if (body == null) return CheckStatus.Error("The update server sent an empty reply")
                val json = JSONObject(body)
                val tag = json.optString("tag_name").trim().removePrefix("v").removePrefix("V")
                if (tag.isEmpty()) return CheckStatus.Error("No release version was found")

                val current = BuildConfig.VERSION_NAME.trim()
                if (!isNewer(tag, current)) return CheckStatus.UpToDate

                val assets = json.optJSONArray("assets")
                var downloadUrl = ""
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val name = asset.optString("name")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            downloadUrl = asset.optString("browser_download_url")
                            break
                        }
                    }
                }
                if (downloadUrl.isEmpty()) {
                    downloadUrl = json.optString("html_url")
                }
                if (downloadUrl.isEmpty()) {
                    return CheckStatus.Error("No download link was found for the update")
                }

                CheckStatus.Available(
                    UpdateInfo(
                        version = tag,
                        downloadUrl = downloadUrl,
                        releaseNotes = json.optString("body").trim()
                    )
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "update check error: ${e.message}")
            CheckStatus.Error(e.message ?: "Could not check for updates")
        }
    }

    /** Starts downloading the APK for [info], updating [downloadState]. */
    fun startDownload(context: Context, info: UpdateInfo) {
        _downloadState.value = DownloadState.Downloading(0f)
        scope.launch {
            withContext(Dispatchers.IO) {
                try {
                    val urls = listOf(info.downloadUrl, LATEST_APK).distinct()
                    var lastCode = 0
                    for (url in urls) {
                        val request = Request.Builder()
                            .url(url)
                            .header("User-Agent", "ytm-android/${BuildConfig.VERSION_NAME}")
                            .header("Accept", "application/octet-stream")
                            .build()
                        val response = client.newCall(request).execute()
                        val done = response.use { resp ->
                            if (!resp.isSuccessful) {
                                lastCode = resp.code
                                Log.w(TAG, "download $url failed: HTTP ${resp.code}")
                                return@use false
                            }
                            val body = resp.body
                            if (body == null) {
                                _downloadState.value = DownloadState.Error("Empty response")
                                return@use true
                            }
                            val total = body.contentLength()
                            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
                            // Remove older downloaded APKs.
                            dir.listFiles()?.forEach { it.delete() }
                            val file = File(dir, "ytm-android-${info.version}.apk")
                            body.byteStream().use { input ->
                                FileOutputStream(file).use { out ->
                                    val buffer = ByteArray(8192)
                                    var downloaded = 0L
                                    while (true) {
                                        val read = input.read(buffer)
                                        if (read == -1) break
                                        out.write(buffer, 0, read)
                                        downloaded += read
                                        val progress = if (total > 0) downloaded.toFloat() / total.toFloat() else -1f
                                        _downloadState.value = DownloadState.Downloading(progress)
                                    }
                                    out.flush()
                                }
                            }
                            _downloadState.value = DownloadState.Ready(file)
                            true
                        }
                        if (done) return@withContext
                    }
                    _downloadState.value = DownloadState.Error("Download failed: HTTP $lastCode")
                } catch (e: Exception) {
                    Log.w(TAG, "download error: ${e.message}")
                    _downloadState.value = DownloadState.Error(e.message ?: "Download failed")
                }
            }
        }
    }

    /** Resets the download state back to idle. */
    fun resetDownload() {
        val current = _downloadState.value
        if (current is DownloadState.Ready) {
            runCatching { current.file.delete() }
        }
        _downloadState.value = DownloadState.Idle
    }

    /**
     * Launches the system installer for [file]. If the app is not allowed to
     * install unknown apps, opens the relevant settings page instead.
     */
    fun install(context: Context, file: File) {
        val authority = "${context.packageName}.fileprovider"
        val uri = FileProvider.getUriForFile(context, authority, file)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val pm = context.packageManager
            if (!pm.canRequestPackageInstalls()) {
                waitingInstallPermission = true
                val intent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                context.startActivity(intent)
                return
            }
        }
        waitingInstallPermission = false
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }

    /**
     * Called when the app returns to the foreground. If the user just enabled
     * install permission, continue with the installer for the downloaded APK.
     */
    fun onResume(context: Context) {
        if (!waitingInstallPermission) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            return
        }
        waitingInstallPermission = false
        val ready = _downloadState.value as? DownloadState.Ready ?: return
        install(context, ready.file)
    }

    private fun isNewer(remote: String, current: String): Boolean {
        val r = parseVersion(remote)
        val c = parseVersion(current)
        val n = maxOf(r.size, c.size)
        for (i in 0 until n) {
            val rv = r.getOrElse(i) { 0 }
            val cv = c.getOrElse(i) { 0 }
            if (rv != cv) return rv > cv
        }
        return false
    }

    private fun parseVersion(v: String): List<Int> =
        v.split('.').mapNotNull { part ->
            part.trim().takeWhile { it.isDigit() }.toIntOrNull()
        }
}
