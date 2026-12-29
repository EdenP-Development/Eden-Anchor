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
class SupportPeopleTest {
    private val listener=SupportPerson("demo-listener","Example listener","Friend","",
        setOf(SupportSituation.LISTENING,SupportSituation.CALM),"Listens patiently","Avoid late-night calls","Afternoons")
    private val helper=SupportPerson("demo-helper","Example helper","Neighbor","",
        setOf(SupportSituation.PRACTICAL),"Can help with errands","Not available for long conversations","Weekends")
    @Test fun profilesPreserveLegacyPlanAndFilterExplicitly() {
        val data=JSONObject().put("plan",JSONObject().put("contacts","Earlier notes").put("supportPhone","5550101")
            .put("warning","Example early sign")).put("checkIns",org.json.JSONArray().put(JSONObject().put("mood",3)))
        SupportPeople.write(data,listener)
        SupportPeople.write(data,helper)
        assertEquals(listOf(listener,helper),SupportPeople.read(data))
        assertEquals(listOf(listener),SupportPeople.matching(SupportPeople.read(data),SupportSituation.CALM))
        assertTrue(SupportPeople.matching(SupportPeople.read(data),SupportSituation.CARE).isEmpty())
        SupportPeople.write(data,listener.copy(boundaries="Updated limit"))
        assertEquals(2,SupportPeople.read(data).size)
        assertEquals("Updated limit",SupportPeople.read(data).first().boundaries)
        SupportPeople.remove(data,listener.id)
        assertEquals(listOf(helper),SupportPeople.read(data))
        val plan=data.getJSONObject("plan")
        assertEquals("Earlier notes",plan.getString("contacts"))
        assertEquals("5550101",plan.getString("supportPhone"))
        assertEquals("Example early sign",plan.getString("warning"))
        assertEquals(1,data.getJSONArray("checkIns").length())
    }
    @Test fun optionalPhoneAndUnassignedSituations() {
        assertTrue(SupportPeople.validPhone(""))
        assertFalse(SupportPeople.validPhone("abc"))
        assertFalse(SupportPeople.validPhone("---"))
        val person=SupportPerson("demo","Example")
        val data=JSONObject()
        SupportPeople.write(data,person)
        assertEquals(listOf(person),SupportPeople.matching(SupportPeople.read(data),null))
        assertTrue(SupportPeople.matching(SupportPeople.read(data),SupportSituation.LISTENING).isEmpty())
    }
    @Test fun contactIntentsAreUserControlledAndContainNoPlanDetails() {
        val number="+1 (202) 555-0101"
        val dial=SupportContactActions.dial(number)!!
        assertEquals(Intent.ACTION_DIAL,dial.action)
        assertEquals("tel",dial.data?.scheme)
        assertEquals(number,dial.data?.schemeSpecificPart)
        assertNull(dial.extras)
        val message=SupportContactActions.message(number)!!
        assertEquals(Intent.ACTION_SENDTO,message.action)
        assertEquals("smsto",message.data?.scheme)
        assertEquals(number,message.data?.schemeSpecificPart)
        assertEquals("Could you check in with me when you have a moment?",message.getStringExtra("sms_body"))
        listOf("","---","abc","123;456").forEach {
            assertNull(SupportContactActions.dial(it))
            assertNull(SupportContactActions.message(it))
        }
    }
    @Test fun contactButtonsAppearOnlyForSavedPhone() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val context=instrumentation.targetContext
        val store=PrivateStore(context)
        val original=store.read()
        val fixture=JSONObject()
        SupportPeople.write(fixture,listener.copy(phone="+1 (202) 555-0101"))
        SupportPeople.write(fixture,helper)
        fun count(view:View,label:String):Int {
            var n=if(view is TextView && view.text.toString()==label) 1 else 0
            if(view is ViewGroup) for(i in 0 until view.childCount) n+=count(view.getChildAt(i),label)
            return n
        }
        fun find(view:View,label:String):Button? {
            if(view is Button && view.text.toString()==label) return view
            if(view is ViewGroup) for(i in 0 until view.childCount) find(view.getChildAt(i),label)?.let { return it }
            return null
        }
        try {
            store.write(fixture)
            val activity=instrumentation.startActivitySync(Intent(context,MainActivity::class.java)
                .putExtra("anchor_tab","Plan").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                instrumentation.waitForIdleSync()
                instrumentation.runOnMainSync {
                    find(activity.window.decorView,"Who I can reach out to")!!.performClick()
                    assertEquals(1,count(activity.window.decorView,"Open phone dialer"))
                    assertEquals(1,count(activity.window.decorView,"Open message draft"))
                    assertEquals(2,SupportPeople.read(store.read()).size)
                }
            } finally { instrumentation.runOnMainSync { activity.finish() } }
        } finally { store.write(original) }
    }
    @Test fun reviewProfilesFromPlanAndCaptureSyntheticScreen() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val context=instrumentation.targetContext
        val store=PrivateStore(context)
        val original=store.read()
        val fixture=JSONObject()
        SupportPeople.write(fixture,listener)
        SupportPeople.write(fixture,helper)
        fun find(view:View,label:String):TextView? {
            if(view is TextView && view.text.toString()==label) return view
            if(view is ViewGroup) for(i in 0 until view.childCount) find(view.getChildAt(i),label)?.let { return it }
            return null
        }
        try {
            store.write(fixture)
            val activity=instrumentation.startActivitySync(Intent(context,MainActivity::class.java)
                .putExtra("anchor_tab","Plan").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                instrumentation.waitForIdleSync()
                instrumentation.runOnMainSync {
                    (find(activity.window.decorView,"Who I can reach out to") as Button).performClick()
                    val root=activity.window.decorView
                    assertNotNull(find(root,"Example listener"))
                    assertNotNull(find(root,"Listens patiently"))
                    assertNotNull(find(root,"Avoid late-night calls"))
                    assertNotNull(find(root,"Example helper"))
                    assertNotNull(find(root,"All situations"))
                    assertNull(find(root,"Open message draft"))
                }
                instrumentation.waitForIdleSync()
                Thread.sleep(300)
                ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(
                    "screencap -p /data/local/tmp/anchor-support-people.png")).use { it.readBytes() }
                instrumentation.runOnMainSync {
                    (find(activity.window.decorView,"Back to my plan") as Button).performClick()
                    assertNotNull(find(activity.window.decorView,"My support plan"))
                    assertEquals(2,SupportPeople.read(store.read()).size)
                }
            } finally { instrumentation.runOnMainSync { activity.finish() } }
        } finally { store.write(original) }
    }
}
