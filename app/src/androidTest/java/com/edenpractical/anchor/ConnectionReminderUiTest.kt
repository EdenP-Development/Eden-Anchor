package com.edenpractical.anchor

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ConnectionReminderUiTest {
    private fun handle(ctx:Context,id:String):PendingIntent? =
        PendingIntent.getBroadcast(ctx,0,Intent(ctx,ReminderReceiver::class.java)
            .setAction(ConnectionReminders.ACTION)
            .setData(Uri.Builder().scheme("anchor").authority("connection").appendPath(id).build()),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)

    @Test fun chosenPersonReminderCanBeSavedPausedAndRemovedWithoutTaskRecords() {
        val i=InstrumentationRegistry.getInstrumentation()
        val ctx=i.targetContext
        val store=PrivateStore(ctx)
        val before=store.read()
        val fixture=JSONObject()
        SupportPeople.write(fixture,SupportPerson("catchup-ui-fixture","Synthetic person",phone="5550100"))
        var createdId:String?=null
        try {
            store.write(fixture)
            val activity=i.startActivitySync(Intent(ctx,MainActivity::class.java)
                .putExtra("anchor_tab","My circle").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            fun find(v:View,label:String):View? {
                if(v.contentDescription?.toString()==label)return v
                if(v is ViewGroup)for(n in 0 until v.childCount)find(v.getChildAt(n),label)?.let{return it}
                return null
            }
            fun clickText(label:String) {
                repeat(30) {
                    val n=i.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText(label)
                        ?.firstOrNull { it.text?.toString()==label }
                    if(n!=null && (n.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
                            || n.parent?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)==true)) {
                        i.waitForIdleSync();return
                    }
                    android.os.SystemClock.sleep(100)
                }
                error("Unable to activate "+label)
            }
            try {
                i.waitForIdleSync()
                i.runOnMainSync { find(activity.window.decorView,"Set a catch-up reminder for Synthetic person")!!.performClick() }
                clickText("Save")
                val saved=ConnectionReminderStore.read(store.read()).single()
                createdId=saved.id
                assertEquals("catchup-ui-fixture",saved.personId)
                assertTrue(saved.enabled)
                assertNotNull(handle(ctx,saved.id))
                clickText("Edit reminder")
                clickText("Remind me")
                clickText("Save")
                assertFalse(ConnectionReminderStore.read(store.read()).single().enabled)
                assertNull(handle(ctx,saved.id))
                clickText("Edit reminder")
                clickText("Remove")
                clickText("Remove")
                assertTrue(ConnectionReminderStore.read(store.read()).isEmpty())
                assertNull(handle(ctx,saved.id))
                assertFalse(store.read().has("responseLog"))
                assertFalse(store.read().has("accountability"))
                assertTrue(PrivateStore.tasks(store.read()).isEmpty())
            } finally { i.runOnMainSync { activity.finish() } }
        } finally {
            createdId?.let { ConnectionReminders.cancel(ctx,it,true) }
            store.write(before)
        }
    }
}
