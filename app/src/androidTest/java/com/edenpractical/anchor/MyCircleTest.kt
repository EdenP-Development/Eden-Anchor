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
class MyCircleTest {
    @Test fun fixedNotesAreExplicitTextDraftsOnly() {
        val expected=listOf("I'm thinking of you","I love you","Sending you a hug","I'm here for you","Let's talk when we're free","❤️")
        assertEquals(expected,CircleSignal.entries.map { it.message })
        assertEquals(listOf("thinking_of_you","love","hug","here_for_you","talk_when_free","heart"),CircleSignal.entries.map { it.wireKind })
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
                    assertNotNull(find(a.window.decorView,"Anchor friends",false))
                    assertNotNull(find(a.window.decorView,"Friends & requests",true))
                    assertNotNull(find(a.window.decorView,"Send a text",false))
                    assertNotNull(find(a.window.decorView,"Synthetic person",false))
                    assertNotNull(find(a.window.decorView,"Send a little note",true))
                    assertNotNull(find(a.window.decorView,"Add a phone number",true))
                }
                i.waitForIdleSync()
                ParcelFileDescriptor.AutoCloseInputStream(i.uiAutomation.executeShellCommand("screencap -p /data/local/tmp/anchor-my-circle.png")).use { it.readBytes() }
                i.runOnMainSync {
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
    @Test fun circleIsEasyToFindRoutineStillPrecedesOtherToolsAndSettingsAreGrouped() {
        val i=InstrumentationRegistry.getInstrumentation()
        val ctx=i.targetContext
        val store=PrivateStore(ctx)
        val prior=store.read()
        fun labels(v:View):List<TextView> = when(v) {
            is TextView -> listOf(v)
            is ViewGroup -> (0 until v.childCount).flatMap { labels(v.getChildAt(it)) }
            else -> emptyList()
        }
        try {
            val fixture=JSONObject()
            store.write(fixture)
            val a=i.startActivitySync(Intent(ctx,MainActivity::class.java).putExtra("anchor_tab","Today").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    val today=labels(a.window.decorView)
                    fun index(label:String)=today.indexOfFirst { it.text.toString()==label }
                    assertTrue(index("Reach out") in 0 until index("My routine"))
                    assertTrue(index("My safety plan") in 0 until index("My circle"))
                    assertTrue(index("My circle") in 0 until index("My routine"))
                    assertTrue(index("My routine") in 0 until index("Focus mode"))
                    assertEquals(1,today.count { it is Button&&it.text.toString()=="My circle" })
                    (today.first { it is Button&&it.text.toString()=="Settings" } as Button).performClick()
                    val settings=labels(a.window.decorView)
                    fun named(label:String)=settings.single { it.text.toString()==label }
                    assertSame(named("Make it yours").parent,named("Reminder settings").parent)
                    assertSame(named("Your notebook").parent,named("Keep a copy of my notebook").parent)
                    assertSame(named("Starter profiles").parent,named("Reset starter setup").parent)
                    assertSame(named("Help and updates").parent,named("Updates").parent)
                    assertNotSame(named("Your notebook").parent,named("Starter profiles").parent)
                    assertNotNull(named("Only available before you start recording. This does not reset the whole app."))
                    (named("My profile & preferences") as Button).performClick()
                    val profile=labels(a.window.decorView)
                    assertTrue(profile.any { it.text.toString()=="My profile" })
                    assertTrue(profile.any { it is Button && it.text.toString()=="Add a name" })
                    assertTrue(profile.any { it is Button && it.text.toString()=="My friend code & requests" })
                    assertEquals(fixture.toString(),store.read().toString())
                }
            } finally {i.runOnMainSync { a.finish() }}
        } finally {store.write(prior)}
    }

}
