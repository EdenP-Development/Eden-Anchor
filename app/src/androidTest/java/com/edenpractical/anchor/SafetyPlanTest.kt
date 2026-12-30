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

@RunWith(AndroidJUnit4::class)
class SafetyPlanTest {
    @Test fun existingPlanIsPreservedAndFieldsAreLocal() {
        val data=JSONObject().put("plan",JSONObject().put("warning","Synthetic warning")
            .put("actions","Synthetic action").put("contacts","Synthetic contact"))
        assertEquals("Synthetic warning",SafetyPlan.read(data,SafetyField.WARNING))
        assertEquals("Synthetic action",SafetyPlan.read(data,SafetyField.ACTIONS))
        for(field in SafetyField.entries) SafetyPlan.write(data,field," Test "+field.key+" ")
        assertEquals("Synthetic contact",data.getJSONObject("plan").getString("contacts"))
        for(field in SafetyField.entries) assertEquals("Test "+field.key,SafetyPlan.read(data,field))
        val old=data.toString()
        assertThrows(IllegalArgumentException::class.java) { SafetyPlan.write(data,SafetyField.GOALS,"x".repeat(3001)) }
        assertEquals(old,data.toString())
        assertEquals("Plan",AnchorLayout.parent("My safety plan"))
    }
    @Test fun safetyPlanIsReachableWithoutTaskOrCheckInCompletion() {
        val i=InstrumentationRegistry.getInstrumentation()
        val ctx=i.targetContext
        val store=PrivateStore(ctx)
        val before=store.read()
        val fixture=JSONObject().put("plan",JSONObject().put("warning","Synthetic warning").put("actions","Synthetic action"))
        try {
            store.write(fixture)
            val activity=i.startActivitySync(Intent(ctx,MainActivity::class.java)
                .putExtra("anchor_tab","Today").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            fun find(v:View,label:String,button:Boolean):TextView? {
                if(v is TextView&&(!button||v is Button)&&v.text.toString()==label)return v
                if(v is ViewGroup)for(n in 0 until v.childCount)find(v.getChildAt(n),label,button)?.let{return it}
                return null
            }
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    find(activity.window.decorView,"My safety plan",true)!!.performClick()
                    for(label in listOf("Open phone for 911","Call 988","Text 988","Reach out","Take a moment"))
                        assertNotNull(find(activity.window.decorView,label,true))
                    assertNotNull(find(activity.window.decorView,"Synthetic warning",false))
                    assertNotNull(find(activity.window.decorView,"Synthetic action",false))
                    assertEquals(fixture.toString(),store.read().toString())
                }
                i.waitForIdleSync()
                ParcelFileDescriptor.AutoCloseInputStream(i.uiAutomation.executeShellCommand(
                    "screencap -p /data/local/tmp/anchor-safety-plan.png")).use { it.readBytes() }
                i.runOnMainSync {
                    find(activity.window.decorView,"Check-in",true)!!.performClick()
                    assertNotNull(find(activity.window.decorView,"My safety plan",true))
                    find(activity.window.decorView,"Plan",true)!!.performClick()
                    assertNotNull(find(activity.window.decorView,"My safety plan",true))
                    assertEquals(fixture.toString(),store.read().toString())
                }
            } finally { i.runOnMainSync { activity.finish() } }
        } finally { store.write(before) }
    }
}
