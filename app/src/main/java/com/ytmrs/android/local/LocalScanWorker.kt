package com.ytmrs.android.local

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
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
            val request = OneTimeWorkRequestBuilder<LocalScanWorker>()
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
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
