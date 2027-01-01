package com.edenpractical.anchor

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import java.time.*

object Reminders {
    private const val ACTION = "com.edenpractical.anchor.REMINDER"
    const val TEST_ACTION = "com.edenpractical.anchor.TEST_REMINDER"
    const val TEST_TAG = "anchor-reminder-test"
    const val CHANNEL = "routine_reminders"
    fun channel(context: Context) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Routine reminders", NotificationManager.IMPORTANCE_HIGH))
    }
    fun exactAvailable(context: Context): Boolean = Build.VERSION.SDK_INT < 31 ||
        context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
    private fun pending(context: Context, task: DailyTask, day: LocalDate? = null, scheduledMillis: Long = 0L): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).setAction(ACTION)
            .setData(Uri.Builder().scheme("anchor").authority("reminder").appendPath(task.id).build())
            .putExtra("day", day?.toString()).putExtra("scheduledMillis", scheduledMillis)
        return PendingIntent.getBroadcast(context,0,intent,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
    fun cancel(context: Context, task: DailyTask) {
        context.getSystemService(AlarmManager::class.java).cancel(pending(context,task))
    }
    fun schedule(context: Context, task: DailyTask, now: ZonedDateTime = ZonedDateTime.now()) {
        val data = PrivateStore(context).read()
        if(NotebookBackupRestore.remindersPaused(data)) { cancel(context,task);return }
        val due = Accountability.next(data,task,now)
        if (due == null) { cancel(context,task); return }
        val p = pending(context, task, due.toLocalDate(), due.toInstant().toEpochMilli())
        val manager = context.getSystemService(AlarmManager::class.java)
        val millis = due.toInstant().toEpochMilli()
        try {
            if (exactAvailable(context)) manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,millis,p)
            else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,millis,p)
        } catch (_: SecurityException) { manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,millis,p) }
    }
    fun rebuild(context: Context) { PrivateStore.tasks(PrivateStore(context).read()).forEach { schedule(context,it) };AppointmentReminders.rebuild(context);runCatching { ConnectionReminders.rebuild(context) } }
    fun notificationsAvailable(context: Context): Boolean {
        channel(context)
        val manager=context.getSystemService(NotificationManager::class.java)
        return manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE &&
            (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
    }
    fun scheduleTest(context: Context): Boolean {
        if (!notificationsAvailable(context)) return false
        val due=System.currentTimeMillis()+15_000
        val id=ReminderTestReceipt.begin(context,due)
        try {
            val intent=Intent(context,ReminderReceiver::class.java).setAction(TEST_ACTION)
                .putExtra(ReminderTestReceipt.EXTRA_ID,id)
            val pending=PendingIntent.getBroadcast(context,109,intent,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val alarms=context.getSystemService(AlarmManager::class.java)
            context.getSystemService(NotificationManager::class.java).cancel(TEST_TAG,1)
            if(exactAvailable(context)) {
                try { alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,due,pending) }
                catch (_: SecurityException) { alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,due,pending) }
            } else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,due,pending)
            return true
        } catch (e:Exception) {
            ReminderTestReceipt.finish(context,id,ReminderTestReceipt.State.ERROR)
            throw e
        }
    }
    internal fun show(context: Context, tag: String, message: String, focus:Boolean=false,destination:String?=null):Boolean {
        if(!notificationsAvailable(context)) return false
        val open=PendingIntent.getActivity(context,if(destination=="Appointments") 3 else if(focus) 1 else 0,Intent(context,MainActivity::class.java).putExtra("anchor_tab",destination?:if(focus) "Focus" else "Today"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification=Notification.Builder(context,CHANNEL).setSmallIcon(R.drawable.anchor_notification).setColor(0xFF126D70.toInt())
            .setContentTitle("Eden Anchor").setContentText(message)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(open).setAutoCancel(true).build()
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        context.getSystemService(NotificationManager::class.java).notify(tag,1,notification)
        return true
    }
    fun receive(context: Context, intent: Intent) {
        if(intent.action==AppointmentReminders.ACTION) {AppointmentReminders.receive(context,intent);return}
        if(intent.action==ConnectionReminders.ACTION) {ConnectionReminders.receive(context,intent);return}
        if(intent.action == TEST_ACTION) {
            val id=intent.getStringExtra(ReminderTestReceipt.EXTRA_ID)?:return
            val receipt=ReminderTestReceipt.read(context)?:return
            if(!ReminderTestReceipt.isWaiting(context,id) || System.currentTimeMillis()<receipt.dueAt)return
            val state=try {
                if(show(context,TEST_TAG,"Hey, this is the test reminder. Nothing in your routine or medication records has changed."))
                    ReminderTestReceipt.State.POST_REQUESTED else ReminderTestReceipt.State.BLOCKED
            } catch (_:Exception) { ReminderTestReceipt.State.ERROR }
            ReminderTestReceipt.finish(context,id,state)
            return
        }
        if (intent.action != ACTION) { rebuild(context); return }
        val data = PrivateStore(context).read()
        if(NotebookBackupRestore.remindersPaused(data))return
        val task = PrivateStore.tasks(data).find { it.id == intent.data?.lastPathSegment } ?: return
        val now = ZonedDateTime.now()
        val day = intent.getStringExtra("day")?.let { LocalDate.parse(it) } ?: return
        val millis = intent.getLongExtra("scheduledMillis",0L)
        val isValid = Accountability.slots(data,task,day,now.zone).any { it.toInstant().toEpochMilli() == millis }
        if (!isValid) { schedule(context,task,now);return }
        if (now.toInstant().toEpochMilli() < millis) return
        schedule(context,task,now)
        if (day != now.toLocalDate() || data.optJSONObject("responses")?.has(task.key(day)) == true) return
        if (now.toInstant().toEpochMilli() - millis > 60 * 60 * 1000L) return
        val support=Accountability.slot(data,task,day,now.zone)?.toInstant()?.toEpochMilli()==millis
        val focus=!support && FocusMode.due(data,now).any { it.id==task.id }
        if (focus && AttentionReminders.tryPost(context,data,task,day,millis,now)) return
        val preferences=context.getSharedPreferences("anchor_phrase_rotation",Context.MODE_PRIVATE)
        ReminderPhraseRotation.post(preferences,PersonalAnchors.tone(data),ReminderPhrases.context(support,focus)) { message ->
            show(context,task.id,message,focus)
        }
    }
}
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        try { Reminders.receive(context,intent) } catch (_: Exception) { /* No sensitive logging; status is rechecked on open. */ }
    }
}
