package com.ytmrs.android.local

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** Rescans local music in the background: periodic and on demand. */
class LocalScanWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        LocalScanner.scan(applicationContext)
        return Result.success()
    }

    /** Needed if Android runs this scan as a foreground service. */
    override suspend fun getForegroundInfo(): ForegroundInfo {
        val app = applicationContext
        val channelId = "ytm_library_scan"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(channelId) == null) {
                val channel = NotificationChannel(
                    channelId,
                    "Music library",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Local music scan"
                    setShowBadge(false)
                    setSound(null, null)
                }
                nm.createNotificationChannel(channel)
            }
        }
        val notification = NotificationCompat.Builder(app, channelId)
            .setSmallIcon(com.ytmrs.android.R.drawable.ic_notification)
            .setContentTitle("Scanning local music")
            .setContentText("Looking for audio files on this phone")
            .setOngoing(true)
            .setSilent(true)
            .build()
        return ForegroundInfo(7919, notification)
    }

    companion object {
        private const val PERIODIC = "local-scan-periodic"
        private const val NOW = "local-scan-now"

        fun schedulePeriodic(context: Context) {
            val request = PeriodicWorkRequestBuilder<LocalScanWorker>(12, TimeUnit.HOURS).build()
            runCatching {
                WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                    PERIODIC,
                    ExistingPeriodicWorkPolicy.KEEP,
                    request
                )
            }
        }

        fun scanNow(context: Context) {
            // A normal one-time request works on every Android version. Expedited
            // work needs a foreground notification on Android 10 and older.
            val request = OneTimeWorkRequestBuilder<LocalScanWorker>().build()
            runCatching {
                WorkManager.getInstance(context).enqueueUniqueWork(
                    NOW,
                    ExistingWorkPolicy.KEEP,
                    request
                )
            }
        }
    }
}
