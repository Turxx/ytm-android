package com.ytmrs.android.lyrics

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.ytmrs.android.MainActivity
import com.ytmrs.android.R

/** Home screen widget that shows the current lyric line. Ported from LyricsMan. */
class LyricsWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        updateIds(
            context = context,
            manager = appWidgetManager,
            ids = appWidgetIds,
            line = LyricsCoordinator.widgetLine(),
            title = LyricsCoordinator.widgetTrack()
        )
    }

    companion object {
        fun updateAll(context: Context, line: String, title: String) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, LyricsWidget::class.java))
            if (ids.isEmpty()) return
            updateIds(context, manager, ids, line, title)
        }

        private fun updateIds(
            context: Context,
            manager: AppWidgetManager,
            ids: IntArray,
            line: String,
            title: String
        ) {
            val views = RemoteViews(context.packageName, R.layout.lyrics_widget)
            views.setTextViewText(R.id.widget_lyric_current, line.ifBlank { "♪" })
            views.setTextViewText(R.id.widget_track, title)
            views.setViewVisibility(R.id.widget_track, if (title.isBlank()) View.GONE else View.VISIBLE)
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openPending = PendingIntent.getActivity(
                context,
                10,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, openPending)
            views.setOnClickPendingIntent(R.id.widget_lyric_current, openPending)
            for (id in ids) manager.updateAppWidget(id, views)
        }
    }
}
