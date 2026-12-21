package com.ytmrs.android

import android.app.Application
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import com.ytmrs.android.downloads.DownloadManager
import com.ytmrs.android.local.LocalLibrary
import com.ytmrs.android.local.LocalScanWorker

/** App entry point. Starts the local library and watches for new audio files. */
class YtmApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CoreClient.init(this)
        LocalLibrary.init(this)
        DownloadManager.init(this)
        LocalScanWorker.schedulePeriodic(this)
        com.ytmrs.android.storage.AppStorage.scheduleCleanup(this)
        Thread { com.ytmrs.android.storage.AppStorage.trimCache(applicationContext) }.start()
        val handler = Handler(Looper.getMainLooper())
        var lastChange = 0L
        val observer = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                val now = System.currentTimeMillis()
                if (now - lastChange < 10_000L) return
                lastChange = now
                LocalScanWorker.scanNow(this@YtmApp)
            }
        }
        runCatching {
            contentResolver.registerContentObserver(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                true,
                observer
            )
        }
    }
}
