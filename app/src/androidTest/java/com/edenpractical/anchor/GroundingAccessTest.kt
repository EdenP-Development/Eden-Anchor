package com.edenpractical.anchor

import android.content.Intent
import android.os.ParcelFileDescriptor
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GroundingAccessTest {
    @Test fun takeAMomentIsOptionalAndDoesNotChangeRecords() {
        val i=InstrumentationRegistry.getInstrumentation()
        val ctx=i.targetContext
        val store=PrivateStore(ctx)
        val before=store.read()
        val fixture=JSONObject().put("plan",JSONObject().put("warning","Synthetic example"))
        try {
            store.write(fixture)
            val activity=i.startActivitySync(Intent(ctx,MainActivity::class.java)
                .putExtra("anchor_tab","Today").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            fun find(v:View,label:String):Button? {
                if(v is Button&&v.text.toString()==label)return v
                if(v is ViewGroup)for(n in 0 until v.childCount)find(v.getChildAt(n),label)?.let{return it}
                return null
            }
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    assertNotNull(find(activity.window.decorView,"Reach out"))
                    find(activity.window.decorView,"Take a moment")!!.performClick()
                }
                i.waitForIdleSync()
                ParcelFileDescriptor.AutoCloseInputStream(i.uiAutomation.executeShellCommand(
                    "screencap -p /data/local/tmp/anchor-grounding.png")).use { it.readBytes() }
                i.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                i.waitForIdleSync()
                i.runOnMainSync {
                    assertEquals(fixture.toString(),store.read().toString())
                    find(activity.window.decorView,"Check-in")!!.performClick()
                    assertNotNull(find(activity.window.decorView,"Take a moment"))
                    find(activity.window.decorView,"Plan")!!.performClick()
                    assertNotNull(find(activity.window.decorView,"Take a moment"))
                    assertEquals(fixture.toString(),store.read().toString())
                }
            } finally { i.runOnMainSync { activity.finish() } }
        } finally { store.write(before) }
    }
}
