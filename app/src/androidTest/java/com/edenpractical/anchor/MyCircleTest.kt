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
class MyCircleTest {
    @Test fun fixedNotesAreExplicitTextDraftsOnly() {
        val expected=listOf("I'm thinking of you","I love you","Sending you a hug","I'm here for you","Let's talk when we're free")
        assertEquals(expected,CircleSignal.entries.map { it.message })
        assertEquals(listOf("thinking_of_you","love","hug","here_for_you","talk_when_free"),CircleSignal.entries.map { it.wireKind })
        for(signal in CircleSignal.entries) {
            val draft=signal.draft("5550100")!!
            assertEquals(Intent.ACTION_SENDTO,draft.action)
            assertEquals("smsto",draft.data!!.scheme)
            assertEquals("5550100",draft.data!!.schemeSpecificPart)
            assertEquals(signal.message,draft.getStringExtra("sms_body"))
            assertEquals(setOf("sms_body"),draft.extras!!.keySet())
            assertNull(signal.draft(""))
            assertNull(signal.draft("not a number"))
        }
    }
    @Test fun myCircleAccessibleFromTodayAndPlanWithoutChangingPrivateRecord() {
        val i=InstrumentationRegistry.getInstrumentation()
        val ctx=i.targetContext
        val store=PrivateStore(ctx)
        val prior=store.read()
        val fixture=JSONObject()
        SupportPeople.write(fixture,SupportPerson("circle-test","Synthetic person","Friend","5550100"))
        SupportPeople.write(fixture,SupportPerson("circle-no-phone","Synthetic other"))
        fun find(v:View,label:String,button:Boolean):TextView? {
            if(v is TextView&&(!button||v is Button)&&v.text.toString()==label)return v
            if(v is ViewGroup)for(n in 0 until v.childCount)find(v.getChildAt(n),label,button)?.let{return it}
            return null
        }
        try {
            store.write(fixture)
            val a=i.startActivitySync(Intent(ctx,MainActivity::class.java).putExtra("anchor_tab","Today").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    find(a.window.decorView,"My circle",true)!!.performClick()
                    assertNotNull(find(a.window.decorView,"Synthetic person",false))
                    assertNotNull(find(a.window.decorView,"Send a little note",true))
                    assertNotNull(find(a.window.decorView,"Add a phone number",true))
                    find(a.window.decorView,"Back",true)!!.performClick()
                    assertNotNull(find(a.window.decorView,"Reach out",true))
                    find(a.window.decorView,"Plan",true)!!.performClick()
                    find(a.window.decorView,"My circle",true)!!.performClick()
                    find(a.window.decorView,"Back",true)!!.performClick()
                    assertNotNull(find(a.window.decorView,"My support plan",false))
                    assertEquals(fixture.toString(),store.read().toString())
                }
            } finally { i.runOnMainSync { a.finish() } }
        } finally {store.write(prior)}
    }
}
