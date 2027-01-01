package com.edenpractical.anchor

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.graphics.Rect
import android.view.MotionEvent
import android.os.SystemClock
import android.widget.TextView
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
            fun findText(v:View,label:String):View? {
                if(v is TextView && v.text.toString().equals(label,true) && v.isClickable)return v
                if(v is ViewGroup)for(n in 0 until v.childCount)findText(v.getChildAt(n),label)?.let{return it}
                return null
            }
            fun clickActivity(label:String) {
                i.runOnMainSync { assertTrue(findText(activity.window.decorView,label)?.performClick()==true) }
                i.waitForIdleSync()
            }
            fun clickText(label:String) {
                repeat(45) {
                    val n=i.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText(label)
                        ?.firstOrNull { it.text?.toString()?.equals(label,true)==true && it.isVisibleToUser }
                    if(n!=null) {
                        val clicked=n.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK) ||
                            n.parent?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)==true
                        if(!clicked) {
                            val bounds=Rect();n.getBoundsInScreen(bounds)
                            if(bounds.isEmpty){SystemClock.sleep(100);return@repeat}
                            val start=SystemClock.uptimeMillis()
                            val down=MotionEvent.obtain(start,start,MotionEvent.ACTION_DOWN,bounds.centerX().toFloat(),bounds.centerY().toFloat(),0)
                            val up=MotionEvent.obtain(start,start+30,MotionEvent.ACTION_UP,bounds.centerX().toFloat(),bounds.centerY().toFloat(),0)
                            try { i.sendPointerSync(down);i.sendPointerSync(up) } finally { down.recycle();up.recycle() }
                        }
                        i.waitForIdleSync();return
                    }
                    SystemClock.sleep(100)
                }
                error("Unable to activate dialog control "+label+"; root="+i.uiAutomation.rootInActiveWindow?.className)
            }
            try {
                i.waitForIdleSync()
                i.runOnMainSync { find(activity.window.decorView,"Set a catch-up reminder for Synthetic person")!!.performClick() }
                clickText("Save")
                println("Catch-up fixture: saved initial reminder")
                val saved=ConnectionReminderStore.read(store.read()).single()
                createdId=saved.id
                assertEquals("catchup-ui-fixture",saved.personId)
                assertTrue(saved.enabled)
                assertNotNull(handle(ctx,saved.id))
                clickActivity("Edit reminder")
                clickText("Remind me")
                clickText("Save")
                assertFalse(ConnectionReminderStore.read(store.read()).single().enabled)
                assertNull(handle(ctx,saved.id))
                println("Catch-up fixture: paused and canceled pending handle")
                clickActivity("Edit reminder")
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
