package com.edenpractical.anchor

import android.content.Intent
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
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class MoodHistoryScreenTest {
    @Test fun syntheticHistoryDisplaysCountsAndPeriodWithoutChangingRecords() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val context=instrumentation.targetContext
        val store=PrivateStore(context)
        val original=store.read()
        val fixture=JSONObject()
        val day=LocalDate.now()
        val zone=ZoneId.systemDefault()
        listOf(0L to 3,0L to 5,2L to 2,4L to 4,12L to 1).forEach { (ago,mood) ->
            val time=day.minusDays(ago).atTime(LocalTime.NOON).atZone(zone).toInstant()
            CheckInRecords.save(fixture,mood,if(ago==0L && mood==3) "Synthetic note for this day" else "",time)
        }
        fun find(view:View,label:String):TextView? {
            if(view is TextView && view.text.toString()==label) return view
            if(view is ViewGroup) for(i in 0 until view.childCount) find(view.getChildAt(i),label)?.let { return it }
            return null
        }
        fun shell(command:String) {
            ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.readBytes() }
        }
        try {
            store.write(fixture)
            val activity=instrumentation.startActivitySync(Intent(context,MainActivity::class.java)
                .putExtra("anchor_tab","History").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                instrumentation.waitForIdleSync()
                instrumentation.runOnMainSync {
                    val root=activity.window.decorView
                    (find(root,"Mood over time") as Button).performClick()
                    assertNotNull(find(root,"Mood timeline"))
                    assertNotNull(find(root,"4 check-ins"))
                    assertNotNull(find(root,"3 of 7 days with records"))
                    assertNotNull(find(root,"No check-ins"))
                    assertNotNull(find(root,"Okay to Very good • 2 recorded"))
                }
                instrumentation.waitForIdleSync()
                Thread.sleep(300)
                shell("screencap -p /data/local/tmp/anchor-mood-history.png")
                instrumentation.runOnMainSync {
                    val date=day.format(java.time.format.DateTimeFormatter.ofPattern("EEE, MMM d"))
                    (find(activity.window.decorView,date) as Button).performClick()
                }
                instrumentation.waitForIdleSync()
                val dialogRoot=instrumentation.uiAutomation.rootInActiveWindow
                assertNotNull(dialogRoot)
                assertTrue(dialogRoot.findAccessibilityNodeInfosByText("Synthetic note for this day").isNotEmpty())
                instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                instrumentation.waitForIdleSync()
                instrumentation.runOnMainSync {
                    val root=activity.window.decorView
                    (find(root,"30 days") as Button).performClick()
                    assertNotNull(find(root,"5 check-ins"))
                    assertNotNull(find(root,"4 of 30 days with records"))
                    assertEquals(5,store.read().getJSONArray("checkIns").length())
                    (find(root,"Back to History") as Button).performClick()
                    assertNotNull(find(root,"Mood over time"))
                }
            } finally { instrumentation.runOnMainSync { activity.finish() } }
        } finally { store.write(original) }
    }
}
