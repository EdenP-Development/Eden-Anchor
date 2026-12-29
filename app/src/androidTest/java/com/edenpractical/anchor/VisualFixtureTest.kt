package com.edenpractical.anchor

import android.content.Intent
import android.os.ParcelFileDescriptor
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import android.widget.ScrollView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class VisualFixtureTest {
    @Test fun populatedDashboardIsReadableAndRecordedTasksRemainAccessible() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val context=instrumentation.targetContext
        val store=PrivateStore(context)
        val original=store.read()
        val today=LocalDate.now()
        val tasks=listOf(
            DailyTask("visual-water","Drink water",7,30,TaskKind.ROUTINE),
            DailyTask("visual-demo-med","Example medication",9,0,TaskKind.MEDICATION,true),
            DailyTask("visual-lunch","Lunch break",13,0,TaskKind.ROUTINE),
            DailyTask("visual-reflect","Evening reflection",19,0,TaskKind.ROUTINE)
        )
        val fixture=JSONObject()
        PrivateStore.putTasks(fixture,tasks)
        fixture.put("responses",JSONObject().put(tasks[0].key(today),
            JSONObject().put("status","COMPLETE").put("title",tasks[0].title).put("time",Instant.now().toString())))
        fun shell(command:String) {
            ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.readBytes() }
        }
        try {
            shell("rm -f /data/local/tmp/anchor-populated-today.png /data/local/tmp/anchor-recorded-today.png")
            store.write(fixture)
            val activity=instrumentation.startActivitySync(Intent(context,MainActivity::class.java)
                .putExtra("anchor_tab","Today").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                fun count(view:View,label:String):Int =
                    (if(view is TextView && view.text.toString()==label) 1 else 0) +
                    (if(view is ViewGroup) (0 until view.childCount).sumOf { count(view.getChildAt(it),label) } else 0)
                fun button(view:View,label:String):Button? {
                    if(view is Button && view.text.toString()==label) return view
                    if(view is ViewGroup) for(i in 0 until view.childCount) button(view.getChildAt(i),label)?.let { return it }
                    return null
                }
                instrumentation.waitForIdleSync()
                instrumentation.runOnMainSync {
                    assertEquals(1,count(activity.window.decorView,"Example medication"))
                    assertEquals(1,count(activity.window.decorView,"Lunch break"))
                    assertEquals(0,count(activity.window.decorView,"Drink water"))
                    assertNotNull(button(activity.window.decorView,"Quick check-in"))
                    assertNotNull(button(activity.window.decorView,"Show recorded tasks (1)"))
                }
                Thread.sleep(300)
                shell("screencap -p /data/local/tmp/anchor-populated-today.png")
                instrumentation.runOnMainSync {
                    button(activity.window.decorView,"Show recorded tasks (1)")!!.performClick()
                    assertEquals(1,count(activity.window.decorView,"Drink water"))
                    assertNotNull(button(activity.window.decorView,"Correct status"))
                    fun scroll(view:View):ScrollView? {
                        if(view is ScrollView) return view
                        if(view is ViewGroup) for(i in 0 until view.childCount) scroll(view.getChildAt(i))?.let { return it }
                        return null
                    }
                    scroll(activity.window.decorView)?.post { scroll(activity.window.decorView)?.fullScroll(View.FOCUS_DOWN) }
                }
                instrumentation.waitForIdleSync()
                Thread.sleep(300)
                shell("screencap -p /data/local/tmp/anchor-recorded-today.png")
            } finally { instrumentation.runOnMainSync { activity.finish() } }
        } finally {
            tasks.forEach { Reminders.cancel(context,it) }
            store.write(original)
        }
    }
}
