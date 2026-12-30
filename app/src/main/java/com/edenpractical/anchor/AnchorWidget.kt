package com.edenpractical.anchor

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.RemoteViews
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class AnchorWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        if(appWidgetIds.isNotEmpty()) manager.updateAppWidget(appWidgetIds,views(context))
    }
    override fun onAppWidgetOptionsChanged(context:Context,manager:AppWidgetManager,appWidgetId:Int,newOptions:Bundle) {
        manager.updateAppWidget(appWidgetId,views(context))
    }
    companion object {
        const val PROGRESS_KEY="widgetShowProgress"
        const val PRIVATE_TEXT="Quick access to your day"
        fun summary(data:JSONObject?,day:LocalDate):String {
            val records=data ?: return PRIVATE_TEXT
            if(!records.optBoolean(PROGRESS_KEY,false))return PRIVATE_TEXT
            return runCatching {
                val tasks=PrivateStore.tasks(records).filter { it.occursOn(day) }
                val responses=records.optJSONObject("responses")
                val recorded=tasks.count { task -> Response.entries.any { response ->
                    response.name==responses?.optJSONObject(task.key(day))?.optString("status")
                } }
                val label=day.format(DateTimeFormatter.ofPattern("MMM d"))
                if(tasks.isEmpty()) "$label • No scheduled tasks" else "$label • $recorded of ${tasks.size} recorded"
            }.getOrDefault(PRIVATE_TEXT)
        }
        fun refresh(context:Context) {
            val manager=AppWidgetManager.getInstance(context)
            val ids=manager.getAppWidgetIds(ComponentName(context,AnchorWidget::class.java))
            if(ids.isNotEmpty())manager.updateAppWidget(ids,views(context))
        }
        fun views(context: Context): RemoteViews =
            views(context,runCatching { PrivateStore(context).read() }.getOrNull(),LocalDate.now())
        fun views(context:Context,data:JSONObject?,day:LocalDate):RemoteViews =
            RemoteViews(context.packageName,R.layout.anchor_widget).apply {
                setTextViewText(R.id.widget_summary,summary(data,day))
                listOf(R.id.widget_today to "Today",R.id.widget_check_in to "Check-in",R.id.widget_plan to "Plan").forEachIndexed { index,(id,tab) ->
                    val intent=Intent(context,MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        .putExtra("anchor_tab",tab)
                    setOnClickPendingIntent(id,PendingIntent.getActivity(context,100+index,intent,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
                }
            }
    }
}
