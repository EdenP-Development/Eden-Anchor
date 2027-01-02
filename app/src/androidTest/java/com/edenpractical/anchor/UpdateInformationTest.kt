package com.edenpractical.anchor

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.ZonedDateTime
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class UpdateInformationTest {
    @Test fun aboutDisplaysInstalledIdentityAndNoFalseUpdateClaim() {
        val i=InstrumentationRegistry.getInstrumentation()
        val context=i.targetContext
        val store=PrivateStore(context)
        val before=store.read().toString()
        val info=InstalledAnchor.read(context)
        assertTrue(info.disposable)
        assertTrue(info.versionCode>0)
        val activity=i.startActivitySync(Intent(context,MainActivity::class.java)
            .putExtra("anchor_tab","Today").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        fun find(v:View,label:String):TextView? {
            if(v is TextView && v.text.toString()==label)return v
            if(v is ViewGroup)for(n in 0 until v.childCount)find(v.getChildAt(n),label)?.let{return it}
            return null
        }
        try {
            i.waitForIdleSync()
            i.runOnMainSync {
                fun tap(label:String) { (find(activity.window.decorView,label) as Button).performClick() }
                tap("Plan");assertNull(find(activity.window.decorView,"Updates"))
                tap("Settings")
                assertNotNull(find(activity.window.decorView,"Reminder settings"))
                assertNotNull(find(activity.window.decorView,"Help & setup"))
                assertNotNull(find(activity.window.decorView,"My profile & preferences"))
                assertNull(find(activity.window.decorView,"There is no official in-app update check yet."))
            }
            i.waitForIdleSync();Thread.sleep(300)
            ParcelFileDescriptor.AutoCloseInputStream(i.uiAutomation.executeShellCommand(
                "screencap -p /data/local/tmp/anchor-settings.png")).use { it.readBytes() }
            i.runOnMainSync {
                (find(activity.window.decorView,"Updates") as Button).performClick()
                assertNotNull(find(activity.window.decorView,"Updates aren't connected yet"))
                assertNotNull(find(activity.window.decorView,"This is a test copy. Use sample information only."))
                assertNull(find(activity.window.decorView,info.displayVersion))
                assertNull(find(activity.window.decorView,"Disposable test build"))
                assertNull(find(activity.window.decorView,"There is no official in-app update check yet."))
                assertEquals("Back to Settings",find(activity.window.decorView,"Back")?.contentDescription)
                assertEquals(before,store.read().toString())
            }
            i.waitForIdleSync();Thread.sleep(300)
            ParcelFileDescriptor.AutoCloseInputStream(i.uiAutomation.executeShellCommand(
                "screencap -p /data/local/tmp/anchor-about-updates.png")).use { it.readBytes() }
            i.runOnMainSync {
                (find(activity.window.decorView,"Know more") as Button).performClick()
                assertNotNull(find(activity.window.decorView,info.displayVersion))
                assertNotNull(find(activity.window.decorView,"Disposable test build"))
                assertNotNull(find(activity.window.decorView,"There is no official in-app update check yet."))
                assertNotNull(find(activity.window.decorView,"You can save a private, protected backup in Settings. Check that it restores before relying on it."))
                assertNotNull(find(activity.window.decorView,"Keep a private backup of anything important. You can make one in Settings."))
                assertNull(find(activity.window.decorView,"A private portable backup and restore option isn't ready yet."))
                (find(activity.window.decorView,"Show less") as Button).performClick()
                assertNull(find(activity.window.decorView,info.displayVersion))
                assertEquals(before,store.read().toString())
                (find(activity.window.decorView,"Back to settings") as Button).performClick()
                assertNotNull(find(activity.window.decorView,"Updates"))
                assertEquals("Back to Plan",find(activity.window.decorView,"Back")?.contentDescription)
                (find(activity.window.decorView,"Back") as Button).performClick()
                assertNotNull(find(activity.window.decorView,"My support plan"))
            }
        } finally { i.runOnMainSync { activity.finish() } }
    }
    @Test fun packageReplacementReceiverRebuildsWithoutEditingRecords() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val store=PrivateStore(context)
        val prior=store.read()
        val future=ZonedDateTime.now().plusHours(1)
        val task=DailyTask(UUID.randomUUID().toString(),"Example routine",future.hour,future.minute,TaskKind.ROUTINE)
        val fixture=JSONObject().put("plan",JSONObject().put("warning","Synthetic example"))
        PrivateStore.putTasks(fixture,listOf(task))
        val updateIntent=Intent(Intent.ACTION_MY_PACKAGE_REPLACED).setPackage(context.packageName)
        @Suppress("DEPRECATION")
        val receivers=context.packageManager.queryBroadcastReceivers(updateIntent,0)
        assertTrue(receivers.any { it.activityInfo.name==ReminderReceiver::class.java.name && !it.activityInfo.exported })
        val alarmIntent=Intent(context,ReminderReceiver::class.java)
            .setAction("com.edenpractical.anchor.REMINDER")
            .setData(Uri.Builder().scheme("anchor").authority("reminder").appendPath(task.id).build())
        try {
            store.write(fixture)
            assertNull(PendingIntent.getBroadcast(context,0,alarmIntent,PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE))
            Reminders.receive(context,updateIntent)
            val pending=PendingIntent.getBroadcast(context,0,alarmIntent,PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
            assertNotNull(pending)
            assertEquals(fixture.toString(),store.read().toString())
        } finally {
            Reminders.cancel(context,task)
            PendingIntent.getBroadcast(context,0,alarmIntent,PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)?.cancel()
            store.write(prior)
        }
    }
}
