package com.edenpractical.anchor

import android.content.Intent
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
class BalancePreferencesTest {
    @Test fun optInWindowsAndClearDoNotTouchRoutine() {
        val data=JSONObject().put("responses",JSONObject().put("example","existing"))
        assertTrue(BalancePreferences.selection(data).isEmpty())
        BalancePreferences.setSelection(data,setOf("a"),100)
        BalancePreferences.setSelection(data,setOf("a","b"),200)
        assertEquals(mapOf("a" to 100L,"b" to 200L),BalancePreferences.selection(data))
        BalancePreferences.setSelection(data,setOf("b"),300)
        BalancePreferences.setSelection(data,setOf("a","b"),400)
        assertEquals(mapOf("a" to 400L,"b" to 200L),BalancePreferences.selection(data))
        BalancePreferences.clear(data)
        assertTrue(BalancePreferences.selection(data).isEmpty())
        assertEquals("existing",data.getJSONObject("responses").getString("example"))
    }
    @Test fun defaultOffAndSettingsHaveNoUsageOrRecordSideEffects() {
        val i=InstrumentationRegistry.getInstrumentation()
        val ctx=i.targetContext
        val store=PrivateStore(ctx)
        val prior=store.read()
        try {
            store.write(JSONObject())
            assertNull(PhoneTime.today(ctx,emptyMap()))
            val activity=i.startActivitySync(Intent(ctx,MainActivity::class.java)
                .putExtra("anchor_tab","Today").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            fun find(view:View,label:String):TextView? {
                if(view is TextView && view.text.toString()==label)return view
                if(view is ViewGroup)for(n in 0 until view.childCount)find(view.getChildAt(n),label)?.let{return it}
                return null
            }
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    fun tap(label:String) { (find(activity.window.decorView,label) as Button).performClick() }
                    assertNull(find(activity.window.decorView,"My Balance"))
                    tap("Settings");tap("Phone time & balance")
                    assertNotNull(find(activity.window.decorView,"Manage phone access"))
                    assertNull(find(activity.window.decorView,"Time in my chosen apps"))
                    assertEquals("{}",store.read().toString())
                }
            } finally { i.runOnMainSync { activity.finish() } }
        } finally { store.write(prior) }
    }
}
