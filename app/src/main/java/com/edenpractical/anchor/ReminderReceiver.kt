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
        val records = PrivateStore(context).read().optJSONObject("responses")
        val due = task.nextReminder(now) { day -> records?.has(task.key(day)) == true }
        if (due == null) { cancel(context,task); return }
        val p = pending(context, task, due.toLocalDate(), due.toInstant().toEpochMilli())
        val manager = context.getSystemService(AlarmManager::class.java)
        val millis = due.toInstant().toEpochMilli()
        try {
            if (exactAvailable(context)) manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,millis,p)
            else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,millis,p)
        } catch (_: SecurityException) { manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,millis,p) }
    }
    fun rebuild(context: Context) { PrivateStore.tasks(PrivateStore(context).read()).forEach { schedule(context,it) } }
    fun receive(context: Context, intent: Intent) {
        if (intent.action != ACTION) { rebuild(context); return }
        val data = PrivateStore(context).read()
        val task = PrivateStore.tasks(data).find { it.id == intent.data?.lastPathSegment } ?: return
        val now = ZonedDateTime.now()
        val day = intent.getStringExtra("day")?.let { LocalDate.parse(it) } ?: return
        val millis = intent.getLongExtra("scheduledMillis",0L)
        val isValid = task.reminderSlots(day, now.zone).any { it.toInstant().toEpochMilli() == millis }
        if (!isValid || now.toInstant().toEpochMilli() < millis) return
        schedule(context,task,now)
        if (day != now.toLocalDate() || data.optJSONObject("responses")?.has(task.key(day)) == true) return
        if (now.toInstant().toEpochMilli() - millis > 60 * 60 * 1000L) return
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        channel(context)
        val open = PendingIntent.getActivity(context,0,Intent(context,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(context, CHANNEL).setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Eden Anchor").setContentText("A scheduled check-in is unconfirmed. Open your routine to review.")
            .setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(open).setAutoCancel(true).build()
        context.getSystemService(NotificationManager::class.java).notify(task.id,1,notification)
    }
}
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        try { Reminders.receive(context,intent) } catch (_: Exception) { /* No sensitive logging; status is rechecked on open. */ }
    }
}
