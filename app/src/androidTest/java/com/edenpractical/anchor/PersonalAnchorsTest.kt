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
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class PersonalAnchorsTest {
    private val first=PersonalAnchor("fictional-1",AnchorKind.LITTLE_THINGS,"The tiny things","Remember the funny little moments.",onToday=true)
    private val second=PersonalAnchor("fictional-2",AnchorKind.MESSAGE,"A little note","One thing at a time.","Example supporter",true)
    private val privateNote=PersonalAnchor("fictional-3",AnchorKind.IDENTITY,"My values","I value curiosity and kindness.")
    @Test fun addEditRemovePreservesOtherRecords() {
        val data=JSONObject().put("plan",JSONObject().put("warning","Example sign"))
            .put("responses",JSONObject().put("example","existing"))
        val originalPlan=data.getJSONObject("plan").toString()
        val originalResponses=data.getJSONObject("responses").toString()
        PersonalAnchors.write(data,first);PersonalAnchors.write(data,second)
        PersonalAnchors.write(data,first.copy(title="Updated example"))
        assertEquals(2,PersonalAnchors.read(data).size)
        assertEquals("Updated example",PersonalAnchors.read(data).first().title)
        PersonalAnchors.remove(data,first.id)
        assertEquals(listOf(second),PersonalAnchors.read(JSONObject(data.toString())))
        assertEquals(originalPlan,data.getJSONObject("plan").toString())
        assertEquals(originalResponses,data.getJSONObject("responses").toString())
        assertFalse(PersonalAnchors.valid(first.copy(body="")))
        assertFalse(PersonalAnchors.valid(first.copy(body="x".repeat(1201))))
    }
    @Test fun previewRequiresBothOptInsAndIgnoresTaskResults() {
        val data=JSONObject()
        listOf(first,second,privateNote).forEach { PersonalAnchors.write(data,it) }
        val day=LocalDate.of(2026,1,1)
        assertNull(PersonalAnchors.preview(data,day))
        PersonalAnchors.setPreview(data,true)
        val p=PersonalAnchors.preview(data,day)
        assertTrue(p in listOf(first,second))
        assertTrue(PersonalAnchors.preview(data,day.plusDays(1)) in listOf(first,second))
        assertNotEquals(p,PersonalAnchors.preview(data,day.plusDays(1)))
        assertFalse(data.has("responses"))
        data.put("responses",JSONObject().put("demo",JSONObject().put("status","SKIPPED")))
        assertEquals(p,PersonalAnchors.preview(data,day))
        PersonalAnchors.setPreview(data,false)
        assertNull(PersonalAnchors.preview(data,day))
    }
    @Test fun toneIsOptionalAndFixedGenericCopy() {
        val data=JSONObject()
        PersonalAnchors.write(data,second)
        assertEquals(ReminderTone.BALANCED,PersonalAnchors.tone(data))
        ReminderTone.entries.forEach { tone ->
            PersonalAnchors.setTone(data,tone)
            assertEquals(tone,PersonalAnchors.tone(data))
            listOf(Pair(false,false),Pair(false,true),Pair(true,false)).forEach { (support,focus) ->
                val msg=PersonalAnchors.reminder(tone,support,focus)
                assertTrue(msg.isNotBlank())
                assertFalse(msg.contains(second.body))
                assertFalse(msg.contains(second.from))
                assertFalse(msg.contains(second.title))
            }
        }
        assertEquals(listOf(second),PersonalAnchors.read(data))
    }
    @Test fun personalScreenAndTodayPreviewAreOptional() {
        val i=InstrumentationRegistry.getInstrumentation()
        val context=i.targetContext
        val store=PrivateStore(context)
        val prior=store.read()
        val fixture=JSONObject()
        listOf(first,second,privateNote).forEach { PersonalAnchors.write(fixture,it) }
        fun find(v:View,label:String):TextView? {
            if(v is TextView && v.text.toString()==label)return v
            if(v is ViewGroup)for(n in 0 until v.childCount)find(v.getChildAt(n),label)?.let { return it }
            return null
        }
        try {
            store.write(fixture)
            val activity=i.startActivitySync(Intent(context,MainActivity::class.java)
                .putExtra("anchor_tab","Plan").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    fun tap(label:String) { (find(activity.window.decorView,label) as Button).performClick() }
                    tap("Open My Anchors")
                    assertNotNull(find(activity.window.decorView,"The tiny things"))
                    assertNotNull(find(activity.window.decorView,"From: Example supporter"))
                    assertNotNull(find(activity.window.decorView,"My values"))
                    assertEquals("Back to Plan",find(activity.window.decorView,"Back")?.contentDescription)
                }
                i.waitForIdleSync();Thread.sleep(300)
                ParcelFileDescriptor.AutoCloseInputStream(i.uiAutomation.executeShellCommand(
                    "screencap -p /data/local/tmp/anchor-my-anchors.png")).use { it.readBytes() }
                i.runOnMainSync {
                    fun tap(label:String) { (find(activity.window.decorView,label) as Button).performClick() }
                    tap("Today")
                    assertNull(find(activity.window.decorView,"My Anchors"))
                    tap("Plan");tap("Open My Anchors")
                    assertNull(find(activity.window.decorView,"Show a personal anchor on Today"))
                    tap("Back");tap("Settings");tap("My profile & preferences")
                    (find(activity.window.decorView,"Show a personal anchor on Today") as CheckBox).performClick()
                    tap("Today")
                    assertNotNull(find(activity.window.decorView,"My Anchors"))
                    assertNull(find(activity.window.decorView,"My values"))
                    assertFalse(store.read().has("responses"))
                    assertFalse(store.read().has("checkIns"))
                }
            } finally { i.runOnMainSync { activity.finish() } }
        } finally { store.write(prior) }
    }
}
