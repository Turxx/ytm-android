package com.ytmrs.android.storage

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import coil.Coil
import com.ytmrs.android.lyrics.LyricsFetcher
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Keeps app cache under 150 MB. Old files are deleted from cache directories
 * automatically on start, on resume and by a periodic worker.
 */
object AppStorage {
    const val CACHE_LIMIT_BYTES: Long = 150L * 1024L * 1024L
    private const val WORK_NAME = "ytm_cache_cleanup"

    private fun cacheDirs(context: Context): List<File> = listOfNotNull(
        context.cacheDir,
        context.externalCacheDir
    ).filter { it.exists() }

    private fun filesUnder(dir: File): List<File> =
        dir.walkTopDown().filter { it.isFile }.toList()

    /** All files in the app cache directories. */
    fun cacheFiles(context: Context): List<File> =
        cacheDirs(context).flatMap { filesUnder(it) }

    /** Current size of the app cache in bytes. */
    fun cacheBytes(context: Context): Long =
        cacheFiles(context).sumOf { it.length() }

    /**
     * Deletes the oldest cache files until the cache is at or below the limit.
     * Files changed in the last minute are skipped so active downloads stay safe.
     */
    fun trimCache(context: Context) {
        runCatching {
            val app = context.applicationContext
            var total = cacheBytes(app)
            if (total <= CACHE_LIMIT_BYTES) return
            val cutoff = System.currentTimeMillis() - 60_000L
            val files = cacheFiles(app).sortedBy { it.lastModified() }
            for (file in files) {
                if (total <= CACHE_LIMIT_BYTES) break
                if (file.lastModified() > cutoff) continue
                val len = file.length()
                if (runCatching { file.delete() }.getOrDefault(false)) {
                    total -= len
                }
            }
            cleanupEmptyDirs(cacheDirs(app))
        }
    }

    /** Removes the whole cache and the saved lyrics cache. */
    fun clearCache(context: Context) {
        runCatching {
            val app = context.applicationContext
            for (dir in cacheDirs(app)) {
                dir.listFiles()?.forEach { child -> runCatching { child.deleteRecursively() } }
            }
            runCatching {
                app.getSharedPreferences(LyricsFetcher.CACHE_PREFS, Context.MODE_PRIVATE)
                    .edit().clear().apply()
                app.getSharedPreferences(LyricsFetcher.TRANSLATION_PREFS, Context.MODE_PRIVATE)
                    .edit().clear().apply()
            }
            runCatching { Coil.imageLoader(app).memoryCache?.clear() }
            runCatching { Coil.imageLoader(app).diskCache?.clear() }
        }
    }

    private fun cleanupEmptyDirs(dirs: List<File>) {
        for (dir in dirs) {
            runCatching {
                dir.walkBottomUp().filter { it.isDirectory && it != dir && it.listFiles().isNullOrEmpty() }
                    .forEach { it.delete() }
            }
        }
    }

    /** Schedules the periodic automatic cleanup every 12 hours. */
    fun scheduleCleanup(context: Context) {
        runCatching {
            val request = PeriodicWorkRequestBuilder<CacheCleanupWorker>(12, TimeUnit.HOURS).build()
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
        val mb = kb / 1024.0
        return String.format(Locale.US, "%.1f MB", mb)
    }

    fun limitLabel(): String = formatBytes(CACHE_LIMIT_BYTES)
}

/** Worker that trims the cache to the 150 MB limit. */
class CacheCleanupWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        AppStorage.trimCache(applicationContext)
        return Result.success()
    }
}
