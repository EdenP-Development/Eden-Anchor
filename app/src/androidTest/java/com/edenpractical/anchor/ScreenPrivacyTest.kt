package com.edenpractical.anchor

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.Switch
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ScreenPrivacyTest {
    @Test fun screenshotsCanBeAllowedAndBlockedLocally() {
        val i=InstrumentationRegistry.getInstrumentation()
        val ctx=i.targetContext
        val prefs=ctx.getSharedPreferences("anchor_screen_privacy",0)
        val previous=prefs.all.toMap()
        prefs.edit().clear().commit()
        fun find(v:View,label:String):TextView? {
            if(v is TextView && v.text.toString()==label)return v
            if(v is ViewGroup)for(n in 0 until v.childCount)find(v.getChildAt(n),label)?.let{return it}
            return null
        }
        try {
            assertTrue(ScreenPrivacy.allows(ctx))
            val activity=i.startActivitySync(Intent(ctx,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    fun secure()=(activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE)!=0
                    assertFalse(secure())
                    (find(activity.window.decorView,"Settings") as Button).performClick()
                    val toggle=find(activity.window.decorView,"Allow screenshots") as Switch
                    assertTrue(toggle.isChecked)
                    toggle.isChecked=false
                    assertTrue(secure())
                    assertFalse(ScreenPrivacy.allows(ctx))
                    toggle.isChecked=true
                    assertFalse(secure())
                    assertTrue(ScreenPrivacy.allows(ctx))
                }
            } finally {i.runOnMainSync {activity.finish()}}
        } finally {
            val editor=prefs.edit().clear()
            (previous["allow_screenshots"] as? Boolean)?.let {editor.putBoolean("allow_screenshots",it)}
            editor.commit()
        }
    }
}
