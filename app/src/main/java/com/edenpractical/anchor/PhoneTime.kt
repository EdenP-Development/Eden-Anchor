package com.edenpractical.anchor

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Process
import java.time.ZonedDateTime

object PhoneTime {
    data class App(val id:String,val label:String)
    @Suppress("DEPRECATION")
    fun hasAccess(context:Context):Boolean = runCatching {
        context.getSystemService(AppOpsManager::class.java)
            .checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,Process.myUid(),context.packageName)==AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)
    @Suppress("DEPRECATION")
    fun apps(context:Context):List<App> = runCatching {
        val intent=Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val pm=context.packageManager
        pm.queryIntentActivities(intent,0).mapNotNull { item ->
            val id=item.activityInfo.packageName
            if(id==context.packageName) null else App(id,item.loadLabel(pm).toString())
        }.distinctBy { it.id }.sortedBy { it.label.lowercase() }
    }.getOrDefault(emptyList())
    /** Explicit view only. No periodic collection or persisted usage history. */
    @Suppress("DEPRECATION")
    fun today(context:Context,selection:Map<String,Long>,now:ZonedDateTime=ZonedDateTime.now()):Map<String,BalanceUsage.Estimate>? {
        if(selection.isEmpty() || !hasAccess(context)) return null
        val end=now.toInstant().toEpochMilli()
        val dayStart=now.toLocalDate().atStartOfDay(now.zone).toInstant().toEpochMilli()
        val start=maxOf(dayStart,selection.values.minOrNull()?:end)
        if(start>=end) return null
        return runCatching {
            val stats=context.getSystemService(UsageStatsManager::class.java)
            val stream=stats.queryEvents(start,end)?:return null
            val event=UsageEvents.Event()
            val selectedEvents=mutableListOf<BalanceUsage.Event>()
            while(stream.hasNextEvent()) {
                if(!stream.getNextEvent(event)) break
                val app=event.packageName?:continue
                val consent=selection[app]?:continue
                if(event.timeStamp<consent) continue
                val type=event.eventType
                if(type==UsageEvents.Event.MOVE_TO_FOREGROUND || type==UsageEvents.Event.MOVE_TO_BACKGROUND) {
                    if(selectedEvents.size>=50000) return null
                    selectedEvents.add(BalanceUsage.Event(app,event.className.orEmpty(),event.timeStamp,
                        type==UsageEvents.Event.MOVE_TO_FOREGROUND))
                }
            }
            if(!hasAccess(context)) return null
            BalanceUsage.estimate(selection,selectedEvents,dayStart,end)
        }.getOrNull()
    }
}
