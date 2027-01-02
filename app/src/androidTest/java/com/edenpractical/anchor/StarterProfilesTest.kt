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
    @Test fun expandedStarterSuggestionsRemainEditableAndPrivate() {
        val root=JSONObject(fixture)
        root.getJSONArray("tasks").getJSONObject(1).put("hour",14).put("minute",30)
        root.getJSONArray("people").getJSONObject(0).put("situations",org.json.JSONArray().put("LISTENING")).put("strengths","Example strength")
        root.put("resources",org.json.JSONArray().put(JSONObject().put("id","ref").put("kind","ARTICLE").put("title","Reference").put("url","https://example.org")))
        root.put("prompts",org.json.JSONArray().put(JSONObject().put("id","idea").put("kind","OTHER").put("title","Personal writing idea").put("prompt","Example question")))
        val p=StarterProfiles.parse(root.toString())
        val data=JSONObject()
        StarterProfiles.apply(data,p,StarterSection.entries.toSet())
        assertEquals(14,StarterDrafts.read(data).first { it.id=="routine" }.hour)
        assertEquals(30,StarterDrafts.read(data).first { it.id=="routine" }.minute)
        assertTrue(PrivateStore.tasks(data).isEmpty())
        assertTrue(JournalEntries.read(data).isEmpty())
        assertEquals(setOf(SupportSituation.LISTENING),SupportPeople.read(data).single().situations)
        assertEquals("",SupportPeople.read(data).single().phone)
        assertEquals("https://example.org",ResourceShelf.read(data).single().url)
        val idea=StarterPrompts.read(data).single()
        StarterPrompts.update(data,idea.copy(prompt="Changed"))
        assertEquals("Changed",StarterPrompts.read(data).single().prompt)
        StarterPrompts.remove(data,idea.id)
        assertTrue(StarterPrompts.read(data).isEmpty())
        root.getJSONArray("tasks").getJSONObject(0).put("hour",8).put("minute",0)
        assertThrows(Exception::class.java) { StarterProfiles.parse(root.toString()) }
        root.getJSONArray("tasks").getJSONObject(0).remove("hour")
        root.getJSONArray("tasks").getJSONObject(0).remove("minute")
        root.getJSONArray("resources").getJSONObject(0).put("url","file:///private")
        assertThrows(Exception::class.java) { StarterProfiles.parse(root.toString()) }
    }
    @Test fun batchRoutineReviewNeverActivatesMedicationOrUntimedTasks() {
        val data=JSONObject()
        val timed=StarterTask("timed",TaskKind.ROUTINE,"Example timed routine",hour=8,minute=15)
        val check=StarterTask("check",TaskKind.CHECK_IN,"Example check-in",hour=14,minute=0)
        val med=StarterTask("med",TaskKind.MEDICATION,"Example medication",hour=8,minute=0)
        val untimed=StarterTask("untimed",TaskKind.ROUTINE,"Untimed routine")
        listOf(timed,check,med,untimed).forEach { StarterDrafts.add(data,it) }
        assertEquals(listOf("timed","check"),StarterDrafts.eligibleRoutines(data).map { it.id })
        assertTrue(PrivateStore.tasks(data).isEmpty())
        assertTrue(StarterDrafts.activateRoutines(data,emptySet()).isEmpty())
        val activated=StarterDrafts.activateRoutines(data,setOf("timed","med","untimed"))
        assertEquals(1,activated.size)
        assertEquals(15,activated.single().minute)
        assertFalse(activated.single().followUps)
        assertEquals(listOf(activated.single()),PrivateStore.tasks(data))
        assertEquals(setOf("check","med","untimed"),StarterDrafts.read(data).map { it.id }.toSet())
        assertTrue(StarterDrafts.activateRoutines(data,setOf("timed")).isEmpty())
        assertFalse(data.has("accountability"))
    }
    @Test fun weekdayStarterRoutinesKeepTheirDaysAndDoNotDuplicate() {
        val root=JSONObject(fixture)
        val tasks=root.getJSONArray("tasks")
        val item=tasks.getJSONObject(1)
        val days=org.json.JSONArray(listOf("WEDNESDAY","THURSDAY"))
        item.put("hour",14).put("minute",0).put("days",days)
        val other=JSONObject(item.toString()).put("id","offday").put("hour",9)
            .put("days",org.json.JSONArray(listOf("SUNDAY","MONDAY")))
        tasks.put(other)
        val parsed=StarterProfiles.parse(root.toString())
        val data=JSONObject()
        StarterProfiles.apply(data,parsed,setOf(StarterSection.TASKS))
        assertEquals(2,StarterDrafts.eligibleRoutines(data).size)
        assertTrue(PrivateStore.tasks(data).isEmpty())
        val added=StarterDrafts.activateRoutines(data,setOf("routine","offday"))
        assertEquals(2,added.size)
        assertEquals(setOf(java.time.DayOfWeek.WEDNESDAY,java.time.DayOfWeek.THURSDAY),added.first { it.hour==14 }.days)
        assertEquals(setOf(java.time.DayOfWeek.SUNDAY,java.time.DayOfWeek.MONDAY),added.first { it.hour==9 }.days)
        assertTrue(added.none { it.followUps })
        StarterProfiles.apply(data,parsed,setOf(StarterSection.TASKS))
        assertTrue(StarterDrafts.eligibleRoutines(data).isEmpty())
        item.put("days",org.json.JSONArray())
        assertThrows(Exception::class.java) { StarterProfiles.parse(root.toString()) }
        item.put("days",org.json.JSONArray(listOf("MONDAY","MONDAY")))
        assertThrows(Exception::class.java) { StarterProfiles.parse(root.toString()) }
        item.put("days",days);item.remove("hour");item.remove("minute")
        assertThrows(Exception::class.java) { StarterProfiles.parse(root.toString()) }
    }
    @Test fun importedTasksRemainUnscheduledAndVisibleInSetup() {
        val i=InstrumentationRegistry.getInstrumentation()
        val ctx=i.targetContext;val store=PrivateStore(ctx);val before=store.read()
        val data=JSONObject()
        val timedFixture=JSONObject(fixture).apply { getJSONArray("tasks").getJSONObject(1).put("hour",9).put("minute",30) }
        StarterProfiles.apply(data,StarterProfiles.parse(timedFixture.toString()),setOf(StarterSection.TASKS))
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
                    assertNotNull(find(activity.window.decorView,"Review suggested routine times"))
                    assertTrue(PrivateStore.tasks(store.read()).isEmpty())
                }
                ParcelFileDescriptor.AutoCloseInputStream(i.uiAutomation.executeShellCommand(
                    "screencap -p /data/local/tmp/anchor-starter-drafts.png")).use { it.readBytes() }
                i.runOnMainSync { find(activity.window.decorView,"Review suggested routine times")!!.performClick() }
                i.waitForIdleSync()
                assertTrue(PrivateStore.tasks(store.read()).isEmpty())
                ParcelFileDescriptor.AutoCloseInputStream(i.uiAutomation.executeShellCommand(
                    "screencap -p /data/local/tmp/anchor-starter-drafts.png")).use { it.readBytes() }
                i.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                i.waitForIdleSync()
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
    @Test fun referencePagesAreImportedWithoutDatedJournalHistoryAndRemainEditable() {
        val raw="""{"schema":"eden-anchor-starter-v1","notebooks":[{"id":"example","name":"Example reference book"}],"prompts":[{"id":"reference","kind":"OTHER","title":"Example reference","prompt":"Keep this draft available.","notebookId":"example","reference":true},{"id":"writing","kind":"DAILY","title":"Example question","prompt":"What happened?"}]}"""
        val profile=StarterProfiles.parse(raw)
        assertTrue(profile.prompts.first().reference)
        assertFalse(profile.prompts.last().reference)
        val d=JSONObject()
        StarterProfiles.apply(d,profile,setOf(StarterSection.JOURNAL))
        assertEquals(2,StarterPrompts.read(d).size)
        assertTrue(JournalEntries.read(d).isEmpty())
        val ref=StarterPrompts.read(d).first { it.reference }
        assertEquals("starter-example",ref.notebookId)
        assertEquals(listOf(ref),StarterPrompts.searchReferences(StarterPrompts.read(d),CustomNotebooks.read(d),"draft example"))
        assertTrue(StarterPrompts.searchReferences(StarterPrompts.read(d),CustomNotebooks.read(d),"question").isEmpty())
        StarterPrompts.update(d,ref.copy(prompt="My edited reference"))
        StarterProfiles.apply(d,profile,setOf(StarterSection.JOURNAL))
        assertEquals("My edited reference",StarterPrompts.read(d).first { it.reference }.prompt)
        CustomNotebooks.remove(d,ref.notebookId)
        assertEquals("",StarterPrompts.read(d).first { it.reference }.notebookId)
        PortableNotebookValidation.validate(d)
        val invalid=JSONObject(raw).apply {getJSONArray("prompts").getJSONObject(0).put("reference","true")}
        assertThrows(Exception::class.java){StarterProfiles.parse(invalid.toString())}
    }
}
