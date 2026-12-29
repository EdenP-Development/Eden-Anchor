package com.edenpractical.anchor

import android.content.Intent
import android.os.ParcelFileDescriptor
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.*

@RunWith(AndroidJUnit4::class)
class ConsistencyScreenTest {
    @Test fun recordsCountWithoutJudgingMoodOrMedicationAndCanHideShortcut() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val context=instrumentation.targetContext
        val store=PrivateStore(context)
        val original=store.read()
        val zone=ZoneId.systemDefault()
        val day=LocalDate.now(zone)
        fun time(offset:Long)=day.minusDays(offset).atTime(12,0).atZone(zone).toInstant()
        val fixture=JSONObject()
        CheckInRecords.save(fixture,1,"",time(0))
        CheckInRecords.save(fixture,5,"",time(1))
        fixture.put("responseLog",JSONArray().put(JSONObject().put("title","Example")
            .put("status","NOT_TAKEN").put("time",time(2).toString())))
        fun find(view:View,label:String):TextView? {
            if(view is TextView && view.text.toString()==label)return view
            if(view is ViewGroup)for(i in 0 until view.childCount)find(view.getChildAt(i),label)?.let{return it}
            return null
        }
        try {
            store.write(fixture)
            val activity=instrumentation.startActivitySync(Intent(context,MainActivity::class.java)
                .putExtra("anchor_tab","History").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                instrumentation.waitForIdleSync()
                instrumentation.runOnMainSync {
                    (find(activity.window.decorView,"My consistency") as Button).performClick()
                    val root=activity.window.decorView
                    assertNotNull(find(root,"3 days"))
                    assertNotNull(find(root,"2 days"))
                    assertNotNull(find(root,"3 days recorded in total"))
                    assertNotNull(find(root,"2 days recorded in total"))
                }
                instrumentation.waitForIdleSync()
                Thread.sleep(300)
                ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(
                    "screencap -p /data/local/tmp/anchor-consistency.png")).use { it.readBytes() }
                instrumentation.runOnMainSync {
                    val root=activity.window.decorView
                    (find(root,"Show streak on Today") as CheckBox).performClick()
                    assertFalse(store.read().optBoolean("showConsistency",true))
                    (find(root,"Today") as Button).performClick()
                    assertNull(find(activity.window.decorView,"3 day recording streak"))
                    assertEquals(2,store.read().getJSONArray("checkIns").length())
                }
            } finally { instrumentation.runOnMainSync { activity.finish() } }
        } finally { store.write(original) }
    }
}
