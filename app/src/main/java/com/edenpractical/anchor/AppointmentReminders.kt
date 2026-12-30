package com.edenpractical.anchor

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.time.*

/** Pure timing rules: no clinical data appears in alarm or notification payloads. */
internal object AppointmentReminderPlan {
    data class Slot(val due:Instant,val latest:Instant)
    fun slot(item:NotebookAppointment,zone:ZoneId):Slot? {
        if(!AppointmentNotebook.valid(item)||item.status!=AppointmentStatus.PLANNED)return null
        val minutes=item.remindMinutes?:return null
        val offsets=zone.rules.getValidOffsets(item.whenLocal)
        if(offsets.size!=1)return null
        val event=item.whenLocal.toInstant(offsets.single())
        val due=event.minusSeconds(minutes*60L)
        val grace=due.plusSeconds(15*60L)
        return Slot(due,if(minutes>0)minOf(grace,event)else grace)
    }
    fun canDeliver(slot:Slot,scheduled:Long,now:Instant)=scheduled==slot.due.toEpochMilli() &&
        !now.isBefore(slot.due)&&now.isBefore(slot.latest)
}

internal object AppointmentReminders {
    const val ACTION="com.edenpractical.anchor.APPOINTMENT_REMINDER"
    private const val EXTRA_DUE="scheduledMillis"
    private const val PREFS="anchor_appointment_reminder_receipts"
    private fun tag(id:String)="appointment:"+id
    private fun pending(context:Context,id:String,flags:Int,due:Long=0):PendingIntent? {
        val intent=Intent(context,ReminderReceiver::class.java).setAction(ACTION)
            .setData(Uri.Builder().scheme("anchor").authority("appointment").appendPath(id).build())
            .putExtra(EXTRA_DUE,due)
        return PendingIntent.getBroadcast(context,0,intent,flags or PendingIntent.FLAG_IMMUTABLE)
    }
    private fun cancelAlarm(context:Context,id:String) {
        pending(context,id,PendingIntent.FLAG_NO_CREATE)?.let {
            context.getSystemService(AlarmManager::class.java).cancel(it);it.cancel()
        }
    }
    fun cancel(context:Context,id:String,removed:Boolean=false) {
        cancelAlarm(context,id)
        context.getSystemService(NotificationManager::class.java).cancel(tag(id),1)
        if(removed)context.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().remove(id).apply()
    }
    private fun recorded(context:Context,id:String,due:Long)=
        context.getSharedPreferences(PREFS,Context.MODE_PRIVATE).getLong(id,Long.MIN_VALUE)==due
    fun refresh(context:Context,id:String) {
        val data=PrivateStore(context).read()
        val item=AppointmentNotebook.read(data).firstOrNull { it.id==id }
        if(item==null){cancel(context,id,true);return}
        if(item.status!=AppointmentStatus.PLANNED||item.remindMinutes==null){cancel(context,id);return}
        schedule(context,data,item,ZonedDateTime.now())
    }
    private fun schedule(context:Context,data:org.json.JSONObject,item:NotebookAppointment,now:ZonedDateTime) {
        val slot=AppointmentReminderPlan.slot(item,now.zone)
        if(NotebookBackupRestore.remindersPaused(data)||slot==null||
            !now.toInstant().isBefore(slot.latest)||recorded(context,item.id,slot.due.toEpochMilli())) {
            cancelAlarm(context,item.id);return
        }
        val due=slot.due.toEpochMilli()
        val alarmAt=maxOf(due,now.toInstant().toEpochMilli()+1000L)
        val intent=requireNotNull(pending(context,item.id,PendingIntent.FLAG_UPDATE_CURRENT,due))
        val manager=context.getSystemService(AlarmManager::class.java)
        try {
            if(Reminders.exactAvailable(context))manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,alarmAt,intent)
            else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,alarmAt,intent)
        }catch(_:SecurityException){manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,alarmAt,intent)}
    }
    fun rebuild(context:Context) {
        val data=PrivateStore(context).read()
        val now=ZonedDateTime.now()
        AppointmentNotebook.read(data).forEach { schedule(context,data,it,now) }
    }
    fun receive(context:Context,intent:Intent) {
        if(intent.action!=ACTION||intent.data?.authority!="appointment")return
        val id=intent.data?.lastPathSegment?:return
        val data=PrivateStore(context).read()
        if(NotebookBackupRestore.remindersPaused(data))return
        val item=AppointmentNotebook.read(data).firstOrNull { it.id==id }?:return
        val now=ZonedDateTime.now()
        val slot=AppointmentReminderPlan.slot(item,now.zone)?:return
        val due=intent.getLongExtra(EXTRA_DUE,Long.MIN_VALUE)
        if(!AppointmentReminderPlan.canDeliver(slot,due,now.toInstant())||recorded(context,id,due))return
        if(Reminders.show(context,tag(id),"Hey, something's coming up in your calendar notebook.",destination="Appointments")) {
            context.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().putLong(id,due).commit()
            cancelAlarm(context,id)
        }
    }
}
