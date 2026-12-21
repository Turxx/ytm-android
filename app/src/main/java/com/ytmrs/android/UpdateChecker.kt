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
import java.util.concurrent.TimeUnit

/**
 * Checks GitHub releases for a newer version of the app, downloads the new APK
 * inside the app with a progress value, and launches the system installer so
 * the app updates in place (user data is kept).
 */
object UpdateChecker {
    private const val TAG = "YtmUpdate"
    private const val API_URL = "https://api.github.com/repos/Turxx/ytm-android/releases/latest"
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
        try {
            val request = Request.Builder()
                .url(API_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "ytm-android/${BuildConfig.VERSION_NAME}")
                .build()
            val response = client.newCall(request).execute()
            response.use { resp ->
                if (!resp.isSuccessful) {
                    Log.w(TAG, "update check failed: HTTP ${resp.code}")
                    return@withContext CheckStatus.Error("Could not check for updates (HTTP ${resp.code})")
                }
                val body = resp.body?.string()
                if (body == null) return@withContext CheckStatus.Error("The update server sent an empty reply")
                val json = JSONObject(body)
                val tag = json.optString("tag_name").trim().removePrefix("v").removePrefix("V")
                if (tag.isEmpty()) return@withContext CheckStatus.Error("No release version was found")

                val current = BuildConfig.VERSION_NAME.trim()
                if (!isNewer(tag, current)) return@withContext CheckStatus.UpToDate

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
                    return@withContext CheckStatus.Error("No download link was found for the update")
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
                    val request = Request.Builder().url(info.downloadUrl).build()
                    val response = client.newCall(request).execute()
                    response.use { resp ->
                        if (!resp.isSuccessful) {
                            _downloadState.value = DownloadState.Error("Download failed: HTTP ${resp.code}")
                            return@withContext
                        }
                        val body = resp.body
                        if (body == null) {
                            _downloadState.value = DownloadState.Error("Empty response")
                            return@withContext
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
                    }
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
