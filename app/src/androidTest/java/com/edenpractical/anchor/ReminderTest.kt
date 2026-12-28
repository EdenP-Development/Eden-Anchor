package com.edenpractical.anchor

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.ZonedDateTime
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ReminderTest {
    private fun waitFor(manager: NotificationManager, tag:String): android.service.notification.StatusBarNotification? {
        repeat(30) { manager.activeNotifications.firstOrNull { it.tag==tag }?.let { return it }; Thread.sleep(100) }
        return null
    }
    @Test fun testNotificationIsGenericAndDoesNotEditRecords() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val context=instrumentation.targetContext
        if(Build.VERSION.SDK_INT>=33)instrumentation.uiAutomation.grantRuntimePermission(context.packageName,Manifest.permission.POST_NOTIFICATIONS)
        val manager=context.getSystemService(NotificationManager::class.java)
        val before=PrivateStore(context).read().toString()
        try {
            Reminders.receive(context,Intent(Reminders.TEST_ACTION))
            val notification=waitFor(manager,Reminders.TEST_TAG)
            assertNotNull(notification)
            assertTrue(notification!!.notification.extras.getCharSequence(android.app.Notification.EXTRA_TEXT).toString().contains("No routine or medication record was changed"))
            assertEquals(before,PrivateStore(context).read().toString())
        } finally { manager.cancel(Reminders.TEST_TAG,1) }
    }
    @Test fun confirmedOccurrenceSuppressesNotification() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val context=instrumentation.targetContext
        if(Build.VERSION.SDK_INT>=33)instrumentation.uiAutomation.grantRuntimePermission(context.packageName,Manifest.permission.POST_NOTIFICATIONS)
        val manager=context.getSystemService(NotificationManager::class.java)
        val store=PrivateStore(context)
        val original=store.read()
        val now=ZonedDateTime.now()
        val task=DailyTask(UUID.randomUUID().toString(),"SYNTHETIC private fixture",now.hour,now.minute,TaskKind.ROUTINE)
        val day=now.toLocalDate()
        val due=task.occurrence(day,now.zone).toInstant().toEpochMilli()
        val fixture=JSONObject()
        PrivateStore.putTasks(fixture,listOf(task))
        val intent=Intent("com.edenpractical.anchor.REMINDER").setData(Uri.parse("anchor://reminder/${task.id}"))
            .putExtra("day",day.toString()).putExtra("scheduledMillis",due)
        try {
            store.write(fixture)
            Reminders.receive(context,intent)
            val visible=waitFor(manager,task.id)
            assertNotNull(visible)
            assertFalse(visible!!.notification.extras.getCharSequence(android.app.Notification.EXTRA_TEXT).toString().contains(task.title))
            manager.cancel(task.id,1)
            repeat(30) { if(manager.activeNotifications.any{it.tag==task.id}) Thread.sleep(100) }
            fixture.put("responses",JSONObject().put(task.key(day),JSONObject().put("status","COMPLETE")))
            store.write(fixture)
            Reminders.receive(context,intent)
            Thread.sleep(300)
            assertFalse(manager.activeNotifications.any{it.tag==task.id})
        } finally { Reminders.cancel(context,task);manager.cancel(task.id,1);store.write(original) }
    }
}
