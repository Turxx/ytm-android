package com.ytmrs.android.playback

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.widget.RemoteViews
import com.ytmrs.android.MainActivity
import com.ytmrs.android.R
import com.ytmrs.core.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/** Capsule "Now Playing" home screen widget: circular art with progress ring, controls. */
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
        private val favorites: MutableSet<String> =
            java.util.Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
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
            views.setOnClickPendingIntent(R.id.widget_prev, action(context, 21, PlaybackService.ACTION_WIDGET_PREVIOUS))
            views.setOnClickPendingIntent(R.id.widget_toggle, action(context, 22, PlaybackService.ACTION_TOGGLE))
            views.setOnClickPendingIntent(R.id.widget_next, action(context, 23, PlaybackService.ACTION_WIDGET_NEXT))

            val progress = if (track != null && durationMs > 0 && !buffering) {
                (positionMs.coerceIn(0L, durationMs).toFloat() / durationMs.toFloat())
            } else 0f

            if (track == null) {
                views.setTextViewText(R.id.widget_title, "Nothing playing")
                views.setTextViewText(R.id.widget_artist, "Tap to open ytm-android")
                views.setImageViewResource(R.id.widget_toggle, android.R.drawable.ic_media_play)
                views.setImageViewBitmap(R.id.widget_art, artWithRing(context, null, 0f))
            } else {
                views.setTextViewText(R.id.widget_title, track.title)
                views.setTextViewText(
                    R.id.widget_artist,
                    track.artists.joinToString(", ") { it.name }.ifBlank { "ytm-android" }
                )
                views.setImageViewResource(
                    R.id.widget_toggle,
                    if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
                )
                views.setImageViewBitmap(R.id.widget_art, artWithRing(context, art, progress))
            }
            for (id in ids) manager.updateAppWidget(id, views)
        }

        /** Draws the album art as a circle with an amber progress ring, like a capsule player. */
        private fun artWithRing(context: Context, src: Bitmap?, progress: Float): Bitmap {
            val density = context.resources.displayMetrics.density
            val size = (58f * density).toInt().coerceAtLeast(64)
            val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val cx = size / 2f
            val r = size / 2f

            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#FF3B3324")
            }
            canvas.drawCircle(cx, cx, r, bg)

            val ringWidth = size * 0.055f
            val ringRadius = r - ringWidth
            if (src != null) {
                val square = centerCropSquare(src)
                val shader = BitmapShader(square, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                val scale = (ringRadius * 2f) / square.width.toFloat()
                val matrix = Matrix().apply {
                    setScale(scale, scale)
                    postTranslate(cx - ringRadius, cx - ringRadius)
                }
                shader.setLocalMatrix(matrix)
                val artPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader }
                canvas.drawCircle(cx, cx, ringRadius, artPaint)
            }

            val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = ringWidth
                strokeCap = Paint.Cap.ROUND
                color = Color.parseColor("#33FFFFFF")
            }
            canvas.drawCircle(cx, cx, ringRadius, ringPaint)
            val sweep = 360f * progress.coerceIn(0f, 1f)
            if (sweep > 0.5f) {
                ringPaint.color = Color.parseColor("#FFFFC24B")
                val rect = RectF(cx - ringRadius, cx - ringRadius, cx + ringRadius, cx + ringRadius)
                canvas.drawArc(rect, -90f, sweep, false, ringPaint)
            }
            return out
        }

        private fun centerCropSquare(src: Bitmap): Bitmap {
            val side = minOf(src.width, src.height)
            if (side <= 0) return src
            val x = (src.width - side) / 2
            val y = (src.height - side) / 2
            return Bitmap.createBitmap(src, x, y, side, side)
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
