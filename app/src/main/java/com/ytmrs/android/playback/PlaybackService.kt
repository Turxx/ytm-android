package com.ytmrs.android.playback

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.provider.Settings
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.MediaStyleNotificationHelper
import com.ytmrs.android.CoreClient
import com.ytmrs.android.MainActivity
import com.ytmrs.android.R
import com.ytmrs.android.lyrics.LockLyricsActivity
import com.ytmrs.android.lyrics.LyricsCoordinator
import com.ytmrs.core.Rating
import com.ytmrs.core.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/** Keeps playback alive in the background and shows the media notification. */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var manager: PlaybackManager? = null
    private var screenOffRegistered = false
    private var playerListener: Player.Listener? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var artworkUrl: String? = null
    private var artworkBitmap: Bitmap? = null
    private var artworkJob: Job? = null
    private var progressJob: Job? = null

    /** Shows the lyrics screen on the lock screen when the screen turns off. */
    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            if (intent?.action != Intent.ACTION_SCREEN_OFF) return
            val playback = manager ?: return
            if (!LyricsCoordinator.autoLock.value || !playback.state.playing) return
            // Only cover the lock screen when there are lyrics to show. Without
            // lyrics the user's normal lock screen stays.
            if (!LyricsCoordinator.hasLyricsNow()) return
            if (!Settings.canDrawOverlays(context)) return
            runCatching { LockLyricsActivity.start(context, fromLock = true) }
        }
    }

    private val callback = object : MediaSession.Callback {
        override fun onMediaButtonEvent(
            session: MediaSession,
            controllerInfo: MediaSession.ControllerInfo,
            intent: Intent
        ): Boolean {
            val event: KeyEvent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
            }
            if (event == null) return false
            if (event.action == KeyEvent.ACTION_DOWN) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_MEDIA_NEXT -> {
                        manager?.skipNext()
                        return true
                    }
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                        manager?.skipPrevious()
                        return true
                    }
                }
            }
            return false
        }
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        CoreClient.init(applicationContext)
        val playback = PlaybackManager.get(applicationContext)
        manager = playback
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        session = MediaSession.Builder(this, playback.sessionPlayer())
            .setId("ytm-android")
            .setCallback(callback)
            .setSessionActivity(open)
            .build()
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                refreshNotification()
            }
        }
        playerListener = listener
        playback.player.addListener(listener)
        if (!screenOffRegistered) {
            registerReceiver(screenOffReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
            screenOffRegistered = true
        }
        refreshNotification()
        // Keep the notification progress bar in step with the song position.
        progressJob = scope.launch {
            while (isActive) {
                delay(500)
                val current = manager ?: continue
                if (current.state.playing || current.state.buffering) {
                    refreshNotification(updateWidget = false)
                }
            }
        }
    }

    /** Media3 calls this on state changes; we build our own notification. */
    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        refreshNotification()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PREVIOUS -> {
                manager?.skipPrevious()
                return START_STICKY
            }
            ACTION_TOGGLE -> {
                manager?.togglePlayPause()
                return START_STICKY
            }
            ACTION_NEXT -> {
                manager?.skipNext()
                return START_STICKY
            }
            ACTION_STOP -> {
                manager?.clearQueue()
                return START_STICKY
            }
            ACTION_WIDGET_PREVIOUS -> {
                manager?.skipPrevious()
                return START_STICKY
            }
            ACTION_WIDGET_NEXT -> {
                manager?.skipNext()
                return START_STICKY
            }
            ACTION_FAVORITE -> {
                scope.launch { toggleFavorite() }
                return START_STICKY
            }
        }
        return super.onStartCommand(intent, flags, startId)
    }

    /** Widget star: toggle the like of the current song (signed in only). */
    private suspend fun toggleFavorite() {
        val playback = manager ?: return
        val track = playback.state.current ?: return
        runCatching {
            val current = CoreClient.io { rating(track.id) }
            val liked = current != Rating.LIKE
            if (liked) {
                CoreClient.io { like(track.id, true) }
            } else {
                CoreClient.io { like(track.id, false) }
            }
            CoreClient.persistSession()
            NowPlayingWidget.setFavorite(track.id, liked)
        }
        NowPlayingWidget.updateAll(applicationContext)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val playback = manager
        if (playback != null && (playback.state.playing || playback.player.playWhenReady)) {
            // Keep playing after the app is swiped from recents.
            return
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        if (screenOffRegistered) {
            runCatching { unregisterReceiver(screenOffReceiver) }
            screenOffRegistered = false
        }
        playerListener?.let { manager?.player?.removeListener(it) }
        playerListener = null
        artworkJob?.cancel()
        progressJob?.cancel()
        progressJob = null
        scope.cancel()
        session?.release()
        session = null
        manager = null
        super.onDestroy()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Playback",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Media controls for ytm-android"
                setShowBadge(false)
                enableLights(false)
                enableVibration(false)
                setSound(null, null)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun refreshNotification(updateWidget: Boolean = true) {
        val playback = manager ?: return
        val state = playback.state
        val track = state.current
        if (track == null) {
            try {
                NotificationManagerCompat.from(this).cancel(NOTIFY_ID)
            } catch (_: Exception) {
                // Ignore.
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
            if (updateWidget) NowPlayingWidget.updateAll(this)
            return
        }
        val artwork = track.thumbs
            .maxByOrNull { it.width.toLong() * it.height.toLong() }
            ?.url
        loadArtwork(artwork)
        val notification = buildNotification(playback, track, state.playing, state.buffering, artwork)
        try {
            startForeground(NOTIFY_ID, notification)
        } catch (_: Exception) {
            try {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
                ) {
                    NotificationManagerCompat.from(this).notify(NOTIFY_ID, notification)
                }
            } catch (_: SecurityException) {
                // Notification permission was not granted.
            }
        }
        if (updateWidget) NowPlayingWidget.updateAll(this)
    }

    private fun loadArtwork(url: String?) {
        if (url == artworkUrl) return
        artworkUrl = url
        artworkBitmap = null
        artworkJob?.cancel()
        if (url == null) return
        artworkJob = scope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                runCatching {
                    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 4000
                        readTimeout = 4000
                    }
                    try {
                        conn.inputStream.use { BitmapFactory.decodeStream(it) }
                    } finally {
                        conn.disconnect()
                    }
                }.getOrNull()
            }
            if (artworkUrl == url) {
                artworkBitmap = bitmap
                refreshNotification()
            }
        }
    }

    private fun buildNotification(
        playback: PlaybackManager,
        track: Track,
        playing: Boolean,
        buffering: Boolean,
        artworkUrl: String?
    ): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        fun action(code: Int, action: String): PendingIntent = PendingIntent.getService(
            this,
            code,
            Intent(this, PlaybackService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val artist = track.artists.joinToString(", ") { it.name }
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(track.title)
            .setContentText(artist)
            .setContentIntent(open)
            .setDeleteIntent(action(4, ACTION_STOP))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(playing)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        val durationMs = playback.state.durationMs
        if (durationMs > 0L) {
            val total = durationMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            val at = playback.state.positionMs.coerceIn(0L, durationMs)
                .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            builder.setProgress(total, at, false)
        }
        builder
            .addAction(android.R.drawable.ic_media_previous, "Previous", action(1, ACTION_PREVIOUS))
            .addAction(
                if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (playing) "Pause" else "Play",
                action(2, ACTION_TOGGLE)
            )
            .addAction(android.R.drawable.ic_media_next, "Next", action(3, ACTION_NEXT))
        if (artworkUrl != null && artworkBitmap != null) {
            builder.setLargeIcon(artworkBitmap)
        }
        session?.let { active ->
            val mediaStyle = MediaStyleNotificationHelper.MediaStyle(active)
                .setShowActionsInCompactView(0, 1, 2)
            builder.setStyle(mediaStyle)
        }
        return builder.build()
    }

    companion object {
        private const val CHANNEL_ID = "ytm_playback_v2"
        private const val NOTIFY_ID = 1001
        private const val ACTION_PREVIOUS = "com.ytmrs.android.action.PREVIOUS"
        const val ACTION_TOGGLE = "com.ytmrs.android.action.TOGGLE"
        private const val ACTION_NEXT = "com.ytmrs.android.action.NEXT"
        private const val ACTION_STOP = "com.ytmrs.android.action.STOP"
        const val ACTION_FAVORITE = "com.ytmrs.android.action.FAVORITE"
        const val ACTION_WIDGET_PREVIOUS = "com.ytmrs.android.action.WIDGET_PREVIOUS"
        const val ACTION_WIDGET_NEXT = "com.ytmrs.android.action.WIDGET_NEXT"
    }
}
