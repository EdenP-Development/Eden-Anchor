package com.edenpractical.anchor

import android.Manifest
import android.app.NotificationManager
import android.app.AlarmManager
import android.app.PendingIntent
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
            val id=ReminderTestReceipt.begin(context,System.currentTimeMillis()-1)
            Reminders.receive(context,Intent(Reminders.TEST_ACTION).putExtra(ReminderTestReceipt.EXTRA_ID,id))
            val notification=waitFor(manager,Reminders.TEST_TAG)
            assertNotNull(notification)
            assertEquals(R.drawable.anchor_notification,notification!!.notification.smallIcon.resId)
            assertTrue(context.getDrawable(context.applicationInfo.icon) is android.graphics.drawable.AdaptiveIconDrawable)
            assertTrue(notification.notification.extras.getCharSequence(android.app.Notification.EXTRA_TEXT).toString().contains("Nothing in your routine or medication records has changed"))
            assertEquals(before,PrivateStore(context).read().toString())
            assertEquals(ReminderTestReceipt.State.POST_REQUESTED,ReminderTestReceipt.read(context)?.state)
        } finally { manager.cancel(Reminders.TEST_TAG,1);ReminderTestReceipt.clear(context) }
    }
    @Test fun staleAndEarlyReceiptsNeverPostOrOverwriteLatestTest() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val context=instrumentation.targetContext
        if(Build.VERSION.SDK_INT>=33)instrumentation.uiAutomation.grantRuntimePermission(context.packageName,Manifest.permission.POST_NOTIFICATIONS)
        val manager=context.getSystemService(NotificationManager::class.java)
        manager.cancel(Reminders.TEST_TAG,1)
        try {
            val old=ReminderTestReceipt.begin(context,System.currentTimeMillis()-1)
            val newest=ReminderTestReceipt.begin(context,System.currentTimeMillis()+600_000)
            Reminders.receive(context,Intent(Reminders.TEST_ACTION).putExtra(ReminderTestReceipt.EXTRA_ID,old))
            Reminders.receive(context,Intent(Reminders.TEST_ACTION).putExtra(ReminderTestReceipt.EXTRA_ID,newest))
            Reminders.receive(context,Intent(Reminders.TEST_ACTION))
            assertEquals(newest,ReminderTestReceipt.read(context)?.id)
            assertEquals(ReminderTestReceipt.State.WAITING,ReminderTestReceipt.read(context)?.state)
            assertFalse(ReminderTestReceipt.finish(context,old,ReminderTestReceipt.State.ERROR))
            Thread.sleep(200)
            assertFalse(manager.activeNotifications.any { it.tag==Reminders.TEST_TAG })
        } finally { manager.cancel(Reminders.TEST_TAG,1);ReminderTestReceipt.clear(context) }
    }
    @Test fun realScheduleCreatesWaitingReceiptWithoutChangingRecords() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val context=instrumentation.targetContext
        if(Build.VERSION.SDK_INT>=33)instrumentation.uiAutomation.grantRuntimePermission(context.packageName,Manifest.permission.POST_NOTIFICATIONS)
        val before=PrivateStore(context).read().toString()
        val manager=context.getSystemService(NotificationManager::class.java)
        try {
            val started=System.currentTimeMillis()
            assertTrue(Reminders.scheduleTest(context))
            val receipt=ReminderTestReceipt.read(context)!!
            assertEquals(ReminderTestReceipt.State.WAITING,receipt.state)
            assertTrue(receipt.dueAt>=started+15_000)
            assertEquals(before,PrivateStore(context).read().toString())
        } finally {
            val pending=PendingIntent.getBroadcast(context,109,Intent(context,ReminderReceiver::class.java).setAction(Reminders.TEST_ACTION),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
            if(pending!=null) { context.getSystemService(AlarmManager::class.java).cancel(pending);pending.cancel() }
            manager.cancel(Reminders.TEST_TAG,1);ReminderTestReceipt.clear(context)
        }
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
            assertEquals(R.drawable.anchor_notification,visible!!.notification.smallIcon.resId)
            assertFalse(visible.notification.extras.getCharSequence(android.app.Notification.EXTRA_TEXT).toString().contains(task.title))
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
