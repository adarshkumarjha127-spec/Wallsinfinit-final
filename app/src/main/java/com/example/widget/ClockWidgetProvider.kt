package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.data.WallpaperDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class ClockWidgetProvider : AppWidgetProvider() {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        if (appWidgetIds.isEmpty()) return

        // Synchronously update immediately with default branding to avoid launcher timeouts
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        for (appWidgetId in appWidgetIds) {
            val views = RemoteViews(context.packageName, R.layout.clock_widget_layout).apply {
                setOnClickPendingIntent(R.id.widget_root, pendingIntent)
                setTextViewText(R.id.widget_wallpaper_name, "✦ Walls Infinit")
            }
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }

        // Fetch active wallpaper name asynchronously with goAsync() so the receiver stays alive
        val pendingResult = goAsync()
        scope.launch {
            try {
                val db = WallpaperDatabase.getDatabase(context)
                val settings = db.wallpaperDao().getSettings()
                val activeWpId = settings?.activeWallpaperId ?: 1
                val wp = db.wallpaperDao().getWallpaperById(activeWpId)
                val titleText = if (wp != null) "✦ ${wp.title}" else "✦ Walls Infinit"

                val updateViews = RemoteViews(context.packageName, R.layout.clock_widget_layout).apply {
                    setTextViewText(R.id.widget_wallpaper_name, titleText)
                }
                for (appWidgetId in appWidgetIds) {
                    appWidgetManager.partiallyUpdateAppWidget(appWidgetId, updateViews)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_WALLPAPER_CHANGED) {
            val appWidgetManager = AppWidgetManager.getInstance(context)
            val thisWidget = ComponentName(context, ClockWidgetProvider::class.java)
            val appWidgetIds = appWidgetManager.getAppWidgetIds(thisWidget)
            onUpdate(context, appWidgetManager, appWidgetIds)
        }
    }

    companion object {
        const val ACTION_WALLPAPER_CHANGED = "com.example.widget.ACTION_WALLPAPER_CHANGED"

        fun triggerUpdate(context: Context) {
            val intent = Intent(context, ClockWidgetProvider::class.java).apply {
                action = ACTION_WALLPAPER_CHANGED
            }
            context.sendBroadcast(intent)
        }
    }
}
