package com.edenpractical.anchor

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.DayOfWeek
import java.time.ZonedDateTime
import java.util.UUID

/** Synthetic QA receiver acceptance, not a wall-clock or physical delivery test. */
@RunWith(AndroidJUnit4::class)
class ConnectionReminderDeliveryTest {
    @Test fun receiverPostsPrivateNudgeOnceAndRejectsIneligibleOccurrences() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val ctx=instrumentation.targetContext
        assertTrue("QA application only",ctx.packageName.endsWith(".qa"))
        val store=PrivateStore(ctx)
        val original=store.read()
        val manager=ctx.getSystemService(NotificationManager::class.java)
        val receipt=ctx.getSharedPreferences("anchor_connection_reminder_receipts",Context.MODE_PRIVATE)
        val person=SupportPerson("delivery-fixture-person","Synthetic private name",phone="5550100")
        // A recent whole-minute slot avoids waiting on inexact AlarmManager scheduling.
        val now=ZonedDateTime.now().withSecond(0).withNano(0)
        val recent=now.minusMinutes(1)
        val late=now.minusMinutes(20)
        val days=DayOfWeek.entries.toSet()
        val valid=ConnectionReminder(UUID.randomUUID().toString(),person.id,ReachNeed.DAY_BOTH,recent.toLocalTime(),days)
        val blocked=valid.copy(id=UUID.randomUUID().toString())
        val ids=listOf(valid.id,blocked.id)
        fun fixture(item:ConnectionReminder,paused:Boolean=false,missingPerson:Boolean=false):JSONObject {
            val data=JSONObject()
            SupportPeople.write(data,person)
            ConnectionReminderStore.write(data,item)
            if(paused)data.put(NotebookBackupRestore.REVIEW_KEY,true)
            if(missingPerson)SupportPeople.remove(data,person.id)
            return data
        }
        fun invoke(item:ConnectionReminder,due:ZonedDateTime) {
            val intent=Intent(ctx,ReminderReceiver::class.java)
                .setAction(ConnectionReminders.ACTION)
                .setData(Uri.Builder().scheme("anchor").authority("connection").appendPath(item.id).build())
                .putExtra("scheduledMillis",due.toInstant().toEpochMilli())
            instrumentation.runOnMainSync { ReminderReceiver().onReceive(ctx,intent) }
        }
        fun active(id:String)=manager.activeNotifications.firstOrNull { it.tag=="connection:"+id && it.id==1 }
        fun awaitState(id:String,present:Boolean) {
            repeat(50) {
                if((active(id)!=null)==present)return
                SystemClock.sleep(100)
            }
            assertEquals("Notification presence for synthetic occurrence",present,active(id)!=null)
        }
        fun pending(item:ConnectionReminder)=PendingIntent.getBroadcast(ctx,0,
            Intent(ctx,ReminderReceiver::class.java).setAction(ConnectionReminders.ACTION)
                .setData(Uri.Builder().scheme("anchor").authority("connection").appendPath(item.id).build()),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
        fun reject(item:ConnectionReminder,due:ZonedDateTime,data:JSONObject) {
            store.write(data)
            // Fresh occurrence; no previous receipt can hide incorrect delivery.
            assertFalse(receipt.contains(item.id))
            val before=store.read().toString()
            invoke(item,due)
            SystemClock.sleep(350)
            assertNull(active(item.id))
            assertFalse(receipt.contains(item.id))
            assertEquals(before,store.read().toString())
        }
        try {
            // Debug QA instrumentation only: grant the runtime permission when needed.
            // Android revocation can kill the process; the disposable CI emulator is destroyed.
            if(Build.VERSION.SDK_INT>=33&&ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
                instrumentation.uiAutomation.grantRuntimePermission(ctx.packageName,Manifest.permission.POST_NOTIFICATIONS)
            assertTrue("Notification permission/channel required",ConnectionReminders.notificationsAvailable(ctx))
            val data=fixture(valid)
            store.write(data)
            val before=store.read().toString()
            invoke(valid,recent)
            awaitState(valid.id,true)
            val notification=active(valid.id)!!.notification
            assertEquals(ConnectionReminders.CHANNEL,notification.channelId)
            assertEquals(Notification.VISIBILITY_PRIVATE,notification.visibility)
            assertEquals("Got a little time to catch up with someone?",notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
            assertNotNull(notification.contentIntent)
            assertEquals(recent.toInstant().toEpochMilli(),receipt.getLong(valid.id,Long.MIN_VALUE))
            assertNotNull("Next recurrence should remain scheduled",pending(valid))
            assertEquals(before,store.read().toString())

            // Dismiss the first post, then replay the identical occurrence.
            manager.cancel("connection:"+valid.id,1)
            awaitState(valid.id,false)
            invoke(valid,recent)
            SystemClock.sleep(350)
            assertNull("A replay must not recreate a dismissed notification",active(valid.id))
            assertEquals(before,store.read().toString())

            reject(blocked.copy(enabled=false),recent,fixture(blocked.copy(enabled=false)))
            reject(blocked,recent,fixture(blocked,paused=true))
            reject(blocked,recent,fixture(blocked,missingPerson=true))
            reject(blocked,recent,JSONObject())
            val stale=blocked.copy(at=late.toLocalTime())
            reject(stale,late,fixture(stale))
            val future=now.plusMinutes(5)
            val early=blocked.copy(at=future.toLocalTime())
            reject(early,future,fixture(early))
        } finally {
            ids.forEach { ConnectionReminders.cancel(ctx,it,true) }
            // Preserve the original QA notebook even if a fixture assertion fails.
            store.write(original)
        }
    }
}
