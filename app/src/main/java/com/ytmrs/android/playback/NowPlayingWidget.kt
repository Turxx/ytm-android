package com.ytmrs.android.playback

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.RemoteViews
import com.ytmrs.android.MainActivity
import com.ytmrs.android.R
import com.ytmrs.android.lyrics.LyricsCoordinator
import com.ytmrs.core.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/** 4x4 "Now Playing" home screen widget: art, controls and live lyrics. */
class NowPlayingWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        updateAll(context)
    }

    override fun onEnabled(context: Context) {
        updateAll(context)
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private val artCache = ConcurrentHashMap<String, Bitmap>()
        private val favorites = ConcurrentHashMap.newKeySet<String>()
        private var lastUpdate = 0L

        fun setFavorite(id: String, liked: Boolean) {
            if (liked) favorites.add(id) else favorites.remove(id)
        }

        fun updateAll(context: Context) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(app, NowPlayingWidget::class.java))
            if (ids.isEmpty()) return
            val now = System.currentTimeMillis()
            if (now - lastUpdate in 0..250) return
            lastUpdate = now
            val state = PlaybackManager.get(app).state
            val track = state.current
            val artUrl = track?.thumbs
                ?.maxByOrNull { it.width.toLong() * it.height.toLong() }
                ?.url
            val cached = artUrl?.let { artCache[it] }
            push(app, manager, ids, track, state.playing, state.buffering, state.positionMs, state.durationMs, cached)
            if (artUrl != null && cached == null) {
                scope.launch {
                    val bmp = withContext(Dispatchers.IO) { fetch(artUrl) }
                    if (bmp != null) {
                        artCache[artUrl] = bmp
                        if (artCache.size > 6) artCache.keys.firstOrNull()?.let { artCache.remove(it) }
                        val p = PlaybackManager.get(app).state
                        val ids2 = manager.getAppWidgetIds(ComponentName(app, NowPlayingWidget::class.java))
                        push(app, manager, ids2, p.current, p.playing, p.buffering, p.positionMs, p.durationMs, bmp)
                    }
                }
            }
        }

        private fun push(
            context: Context,
            manager: AppWidgetManager,
            ids: IntArray,
            track: Track?,
            playing: Boolean,
            buffering: Boolean,
            positionMs: Long,
            durationMs: Long,
            art: Bitmap?
        ) {
            val views = RemoteViews(context.packageName, R.layout.now_playing_widget)
            val open = PendingIntent.getActivity(
                context,
                20,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            views.setOnClickPendingIntent(R.id.widget_root, open)
            views.setOnClickPendingIntent(R.id.widget_art, open)
            views.setOnClickPendingIntent(R.id.widget_title, open)
            views.setOnClickPendingIntent(R.id.widget_artist, open)
            if (track == null) {
                views.setTextViewText(R.id.widget_title, "Nothing playing")
                views.setTextViewText(R.id.widget_artist, "Tap to open ytm-android")
                views.setTextViewText(R.id.widget_lyric_current, "♪")
                views.setTextViewText(R.id.widget_lyric_next, "")
                views.setProgressBar(R.id.widget_progress, 1000, 0, false)
                views.setImageViewResource(R.id.widget_toggle, android.R.drawable.ic_media_play)
                views.setImageViewResource(R.id.widget_fav, android.R.drawable.btn_star_big_off)
                views.setImageViewResource(R.id.widget_art, R.mipmap.ic_launcher)
                views.setInt(R.id.widget_art, "setAlpha", 60)
            } else {
                views.setTextViewText(R.id.widget_title, track.title)
                views.setTextViewText(
                    R.id.widget_artist,
                    track.artists.joinToString(", ") { it.name }.ifBlank { "ytm-android" }
                )
                val lines = LyricsCoordinator.lines.value
                val idx = LyricsCoordinator.activeIndex.value
                val nextLine = if (idx in lines.indices) lines.getOrNull(idx + 1)?.text.orEmpty() else ""
                views.setTextViewText(
                    R.id.widget_lyric_current,
                    LyricsCoordinator.widgetLine().ifBlank { "♪" }
                )
                views.setTextViewText(R.id.widget_lyric_next, nextLine)
                val progress = if (durationMs > 0 && !buffering) {
                    ((positionMs.coerceIn(0L, durationMs) * 1000) / durationMs).toInt().coerceIn(0, 1000)
                } else {
                    0
                }
                views.setProgressBar(R.id.widget_progress, 1000, progress, buffering)
                views.setImageViewResource(
                    R.id.widget_toggle,
                    if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
                )
                views.setInt(R.id.widget_art, "setAlpha", 150)
                if (art != null) {
                    views.setImageViewBitmap(R.id.widget_art, art)
                } else {
                    views.setImageViewResource(R.id.widget_art, R.mipmap.ic_launcher)
                }
                views.setImageViewResource(
                    R.id.widget_fav,
                    if (favorites.contains(track.id)) android.R.drawable.btn_star_big_on
                    else android.R.drawable.btn_star_big_off
                )
                views.setOnClickPendingIntent(
                    R.id.widget_prev,
                    action(context, 21, PlaybackService.ACTION_WIDGET_PREVIOUS)
                )
                views.setOnClickPendingIntent(
                    R.id.widget_toggle,
                    action(context, 22, PlaybackService.ACTION_TOGGLE)
                )
                views.setOnClickPendingIntent(
                    R.id.widget_next,
                    action(context, 23, PlaybackService.ACTION_WIDGET_NEXT)
                )
                views.setOnClickPendingIntent(
                    R.id.widget_fav,
                    action(context, 24, PlaybackService.ACTION_FAVORITE)
                )
            }
            for (id in ids) manager.updateAppWidget(id, views)
        }

        private fun action(context: Context, code: Int, action: String): PendingIntent =
            PendingIntent.getService(
                context,
                code,
                Intent(context, PlaybackService::class.java).setAction(action),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

        private fun fetch(url: String): Bitmap? = runCatching {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 4000
                readTimeout = 4000
            }
            try {
                val raw = conn.inputStream.use { BitmapFactory.decodeStream(it) } ?: return null
                val maxSide = 600
                if (raw.width <= maxSide && raw.height <= maxSide) {
                    raw
                } else {
                    val scale = maxSide.toFloat() / maxOf(raw.width, raw.height)
                    Bitmap.createScaledBitmap(
                        raw,
                        (raw.width * scale).toInt().coerceAtLeast(1),
                        (raw.height * scale).toInt().coerceAtLeast(1),
                        true
                    )
                }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }
}
