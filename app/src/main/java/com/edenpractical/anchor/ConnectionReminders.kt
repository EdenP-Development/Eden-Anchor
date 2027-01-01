package com.edenpractical.anchor

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import java.time.Instant
import java.time.ZonedDateTime

/** Optional local reminder only. Never invokes a sender or changes routine records. */
internal object ConnectionReminders {
    const val ACTION="com.edenpractical.anchor.CONNECTION_REMINDER"
    const val CHANNEL="connection_reminders"
    private const val EXTRA_DUE="scheduledMillis"
    private const val PREFS="anchor_connection_reminder_receipts"
    private fun tag(id:String)="connection:"+id
    private fun people(data:org.json.JSONObject)=SupportPeople.read(data).map { it.id }.toSet()
    private fun pending(context:Context,id:String,flags:Int,due:Long=0L):PendingIntent? {
        val intent=Intent(context,ReminderReceiver::class.java).setAction(ACTION)
            .setData(Uri.Builder().scheme("anchor").authority("connection").appendPath(id).build())
            .putExtra(EXTRA_DUE,due)
        return PendingIntent.getBroadcast(context,0,intent,flags or PendingIntent.FLAG_IMMUTABLE)
    }
    private fun cancelAlarm(context:Context,id:String) {
        pending(context,id,PendingIntent.FLAG_NO_CREATE)?.let {
            context.getSystemService(AlarmManager::class.java).cancel(it)
            it.cancel()
        }
    }
    fun cancel(context:Context,id:String,removed:Boolean=false) {
        cancelAlarm(context,id)
        context.getSystemService(NotificationManager::class.java).cancel(tag(id),1)
        if(removed)context.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().remove(id).apply()
    }
    private fun schedule(context:Context,data:org.json.JSONObject,item:ConnectionReminder,now:ZonedDateTime) {
        val due=if(NotebookBackupRestore.remindersPaused(data))null else
            ConnectionReminderPlan.next(item,now,people(data))
        if(due==null){cancel(context,item.id);return}
        val millis=due.toEpochMilli()
        val p=requireNotNull(pending(context,item.id,PendingIntent.FLAG_UPDATE_CURRENT,millis))
        // Ordinary conversation is not an urgent task. Use an inexact alarm and no new permission.
        context.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,millis,p)
    }
    fun refresh(context:Context,id:String) {
        val data=PrivateStore(context).read()
        val item=ConnectionReminderStore.read(data).firstOrNull { it.id==id }
        if(item==null){cancel(context,id,true);return}
        context.getSystemService(NotificationManager::class.java).cancel(tag(id),1)
        schedule(context,data,item,ZonedDateTime.now())
    }
    fun rebuild(context:Context) {
        val data=PrivateStore(context).read()
        val now=ZonedDateTime.now()
        ConnectionReminderStore.read(data).forEach { schedule(context,data,it,now) }
    }
    private fun channel(context:Context):NotificationManager =
        context.getSystemService(NotificationManager::class.java).also {
            it.createNotificationChannel(NotificationChannel(CHANNEL,"Catch-up reminders",NotificationManager.IMPORTANCE_DEFAULT))
        }
    fun notificationsAvailable(context:Context):Boolean {
        val manager=channel(context)
        return manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(CHANNEL)?.importance!=NotificationManager.IMPORTANCE_NONE &&
            (Build.VERSION.SDK_INT<33||context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED)
    }
    fun receive(context:Context,intent:Intent) {
        if(intent.action!=ACTION||intent.data?.authority!="connection")return
        val id=intent.data?.lastPathSegment?:return
        val millis=intent.getLongExtra(EXTRA_DUE,Long.MIN_VALUE)
        if(millis==Long.MIN_VALUE)return
        val data=PrivateStore(context).read()
        if(NotebookBackupRestore.remindersPaused(data))return
        val item=ConnectionReminderStore.read(data).firstOrNull { it.id==id }?:return
        val now=ZonedDateTime.now()
        val receipt=context.getSharedPreferences(PREFS,Context.MODE_PRIVATE)
        val previous=receipt.getLong(id,Long.MIN_VALUE).takeIf { it!=Long.MIN_VALUE }?.let(Instant::ofEpochMilli)
        val deliver=ConnectionReminderPlan.canDeliver(item,Instant.ofEpochMilli(millis),now,people(data),previous)
        schedule(context,data,item,now)
        if(!deliver||!notificationsAvailable(context))return
        val destination=Intent(context,MainActivity::class.java)
            .setData(Uri.Builder().scheme("anchor").authority("connection-open").appendPath(id).build())
            .putExtra("anchor_tab","My circle")
        val open=PendingIntent.getActivity(context,0,destination,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification=Notification.Builder(context,CHANNEL).setSmallIcon(R.drawable.anchor_notification)
            .setColor(0xFF126D70.toInt()).setContentTitle("Eden Anchor")
            .setContentText("Got a little time to catch up with someone?")
            .setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(open).setAutoCancel(true).build()
        // Reserve the occurrence before posting to prevent repeated nudges after process recreation.
        if(receipt.edit().putLong(id,millis).commit())channel(context).notify(tag(id),1,notification)
    }
}
