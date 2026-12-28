package com.edenpractical.anchor

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

class AnchorWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        appWidgetIds.forEach { manager.updateAppWidget(it, views(context)) }
    }
    companion object {
        fun views(context: Context): RemoteViews = RemoteViews(context.packageName,R.layout.anchor_widget).apply {
            listOf(R.id.widget_today to "Today",R.id.widget_check_in to "Check-in",R.id.widget_plan to "Plan").forEachIndexed { index,(id,tab) ->
                val intent=Intent(context,MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra("anchor_tab",tab)
                setOnClickPendingIntent(id,PendingIntent.getActivity(context,100+index,intent,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            }
        }
    }
}
