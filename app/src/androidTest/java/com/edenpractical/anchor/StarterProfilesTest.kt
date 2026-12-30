package com.edenpractical.anchor

import android.content.Intent
import android.os.ParcelFileDescriptor
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StarterProfilesTest {
    private val fixture="""{"schema":"eden-anchor-starter-v1","name":"Synthetic","plan":{"warning":"Example warning","actions":"Example action"},"people":[{"id":"person","name":"Synthetic supporter","relationship":"Friend"}],"anchors":[{"id":"anchor","kind":"MEMORY","title":"Example memory","body":"Example note"}],"tasks":[{"id":"med","kind":"MEDICATION","title":"Synthetic prescription","dose":"Example dose","directions":"Example label"},{"id":"routine","kind":"ROUTINE","title":"Synthetic routine"}]}"""
    @Test fun appliesOnlySelectedNonconflictingDraftsAndNeverSchedules() {
        val p=StarterProfiles.read(fixture.byteInputStream())
        val data=JSONObject().put("preferredName","Existing").put("plan",JSONObject().put("warning","Keep me"))
        StarterProfiles.apply(data,p,setOf(StarterSection.NAME,StarterSection.PLAN,StarterSection.TASKS))
        assertEquals("Existing",PreferredName.read(data))
        assertEquals("Keep me",SafetyPlan.read(data,SafetyField.WARNING))
        assertEquals("Example action",SafetyPlan.read(data,SafetyField.ACTIONS))
        assertEquals(2,StarterDrafts.read(data).size)
        assertTrue(PrivateStore.tasks(data).isEmpty())
        assertTrue(SupportPeople.read(data).isEmpty())
        StarterProfiles.apply(data,p,StarterSection.entries.toSet())
        assertEquals(2,StarterDrafts.read(data).size)
        assertEquals("",SupportPeople.read(data).single().phone)
        assertFalse(PersonalAnchors.previewEnabled(data))
        assertFalse(data.has("accountability"))
        val snapshot=data.toString()
        StarterProfiles.apply(data,p,StarterSection.entries.toSet())
        assertEquals(snapshot,data.toString())
    }
    @Test fun rejectsActiveSchedulePhoneAndBadFields() {
        assertThrows(Exception::class.java) { StarterProfiles.parse(fixture.replace("\"dose\":","\"hour\":9,\"dose\":")) }
        assertThrows(Exception::class.java) { StarterProfiles.parse(fixture.replace("\"relationship\":","\"phone\":\"000\",\"relationship\":")) }
        assertThrows(Exception::class.java) { StarterProfiles.parse(fixture.replace("starter-v1","starter-v2")) }
        assertThrows(Exception::class.java) { StarterProfiles.read(ByteArray(StarterProfiles.MAX_BYTES+1).inputStream()) }
        assertThrows(Exception::class.java) { StarterProfiles.parse(fixture.replace("Example dose","x".repeat(81))) }
    }
    @Test fun importedTasksRemainUnscheduledAndVisibleInSetup() {
        val i=InstrumentationRegistry.getInstrumentation()
        val ctx=i.targetContext;val store=PrivateStore(ctx);val before=store.read()
        val data=JSONObject()
        StarterProfiles.apply(data,StarterProfiles.parse(fixture),setOf(StarterSection.TASKS))
        try {
            store.write(data)
            val activity=i.startActivitySync(Intent(ctx,MainActivity::class.java).putExtra("anchor_tab","Add task")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            fun find(v:View,label:String):Button? {
                if(v is Button&&v.text.toString()==label)return v
                if(v is ViewGroup)for(n in 0 until v.childCount)find(v.getChildAt(n),label)?.let{return it}
                return null
            }
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    assertNotNull(find(activity.window.decorView,"Synthetic prescription • Example dose"))
                    assertNotNull(find(activity.window.decorView,"Synthetic routine"))
                    assertTrue(PrivateStore.tasks(store.read()).isEmpty())
                }
                ParcelFileDescriptor.AutoCloseInputStream(i.uiAutomation.executeShellCommand(
                    "screencap -p /data/local/tmp/anchor-starter-drafts.png")).use { it.readBytes() }
                i.runOnMainSync {
                    find(activity.window.decorView,"Synthetic prescription • Example dose")!!.performClick()
                }
                i.waitForIdleSync()
                assertTrue(PrivateStore.tasks(store.read()).isEmpty())
                i.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                i.waitForIdleSync()
            } finally { i.runOnMainSync { activity.finish() } }
        } finally { store.write(before) }
    }
}
