package com.edenpractical.anchor

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZonedDateTime

/** A locally chosen, dismissible reminder; no app-usage detection or device restrictions. */
object AttentionReminders {
    const val CHANNEL = "attention_followups"
    private const val TAG = "anchor-attention-followup"
    private const val WINDOW = 15 * 60 * 1000L
    private const val COOLDOWN = 30 * 60 * 1000L
    private fun prefs(context: Context) =
        context.getSharedPreferences("anchor_attention_reminders", Context.MODE_PRIVATE)

    fun enabled(context: Context) = prefs(context).getBoolean("enabled", false)
    fun setEnabled(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean("enabled", value).apply()
        if (value) channel(context) else cancel(context)
    }
    fun channel(context: Context) {
        val channel = NotificationChannel(CHANNEL, "Extra follow-up reminders", NotificationManager.IMPORTANCE_HIGH)
        channel.description = "Optional, noticeable reminders for chosen tasks"
        channel.enableVibration(true)
        channel.lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }
    fun cancel(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(TAG, 1)
        prefs(context).edit().remove("activeTask").apply()
    }
    fun cancelForTask(context: Context, taskId: String) {
        if (prefs(context).getString("activeTask", null) == taskId) cancel(context)
    }

    internal fun eligible(data: JSONObject, task: DailyTask, day: LocalDate, scheduled: Long,
                          now: ZonedDateTime): Boolean {
        if (NotebookBackupRestore.remindersPaused(data) || day != now.toLocalDate() ||
            !FocusMode.due(data, now).any { it == task } || !task.followUps) return false
        val slots = task.reminderSlots(day, now.zone)
        if (slots.size != 3 || slots.last().toInstant().toEpochMilli() != scheduled) return false
        if (Accountability.slot(data, task, day, now.zone)?.toInstant()?.toEpochMilli() == scheduled) return false
        return now.toInstant().toEpochMilli() - scheduled in 0..WINDOW
    }

    internal fun outsideCooldown(last: Long, now: Long): Boolean =
        last == 0L || (now >= last && now - last >= COOLDOWN)

    fun tryPost(context: Context, data: JSONObject, task: DailyTask, day: LocalDate,
                scheduled: Long, now: ZonedDateTime): Boolean {
        val at = now.toInstant().toEpochMilli()
        if (!enabled(context) || !eligible(data, task, day, scheduled, now) ||
            !outsideCooldown(prefs(context).getLong("lastPosted", 0L), at) ||
            !Reminders.notificationsAvailable(context)) return false
        return try {
            channel(context)
            val manager = context.getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return false
            val open = PendingIntent.getActivity(context, 108,
                Intent(context, MainActivity::class.java).putExtra("anchor_tab", "Today"),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val message = "Quick pause. Something you planned is still waiting. Review it when you can."
            val notice = Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.anchor_notification).setColor(0xFF126D70.toInt())
                .setContentTitle("Anchor · A little pause").setContentText(message)
                .setStyle(Notification.BigTextStyle().bigText(message))
                .setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(open)
                .setAutoCancel(true).setTimeoutAfter(WINDOW)
                .addAction(Notification.Action.Builder(null, "Review my routine", open).build())
                .build()
            manager.notify(TAG, 1, notice)
            prefs(context).edit().putLong("lastPosted", at).putString("activeTask", task.id).apply()
            manager.cancel(task.id, 1)
            true
        } catch (_: Exception) { false }
    }
}
