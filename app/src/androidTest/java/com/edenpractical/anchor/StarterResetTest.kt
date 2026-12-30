package com.edenpractical.anchor

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StarterResetTest {
    private val fixture="""{"schema":"eden-anchor-starter-v1","name":"Fixture","plan":{"warning":"Synthetic note"},"people":[{"id":"person","name":"Fixture person"}],"anchors":[{"id":"anchor","kind":"LITTLE_THINGS","title":"Fixture anchor","body":"Fixture text"}],"tasks":[{"id":"routine","kind":"ROUTINE","title":"Fixture routine","hour":9,"minute":0}],"resources":[{"id":"resource","kind":"TOOL","title":"Fixture resource"}],"notebooks":[{"id":"book","name":"Fixture notebook"}],"prompts":[{"id":"prompt","kind":"OTHER","title":"Fixture idea","prompt":"Fixture question","notebookId":"book"}]}"""
    private fun importFixture(d:JSONObject) {
        StarterProfiles.apply(d,StarterProfiles.parse(fixture),StarterSection.entries.toSet())
    }
    private fun refusesWithoutMutation(d:JSONObject) {
        val before=d.toString()
        assertFalse(StarterReset.canReset(d))
        assertThrows(IllegalArgumentException::class.java) { StarterReset.reset(d) }
        assertEquals(before,d.toString())
    }
    @Test fun resetAllowsReimportAndKeepsDevicePreferences() {
        val d=JSONObject().put("guideSeen",true).put("showConsistency",false)
        PersonalAnchors.setTone(d,ReminderTone.DIRECT)
        importFixture(d)
        PersonalAnchors.setPreview(d,true)
        assertTrue(StarterReset.hasSetup(d))
        assertTrue(StarterReset.canReset(d))
        StarterReset.reset(d)
        assertFalse(StarterReset.hasSetup(d))
        assertTrue(d.getBoolean("guideSeen"))
        assertFalse(d.getBoolean("showConsistency"))
        assertEquals(ReminderTone.DIRECT,PersonalAnchors.tone(d))
        assertTrue(PrivateStore.tasks(d).isEmpty())
        importFixture(d)
        assertEquals("Fixture",PreferredName.read(d))
        assertEquals(1,CustomNotebooks.read(d).size)
        assertEquals(1,StarterPrompts.read(d).size)
        assertFalse(PersonalAnchors.previewEnabled(d))
    }
    @Test fun activeTasksAndAppointmentsBlockReset() {
        val d=JSONObject();importFixture(d)
        PrivateStore.putTasks(d,listOf(DailyTask("fixture-task","Fixture",9,0,TaskKind.ROUTINE)))
        refusesWithoutMutation(d)
        val p=JSONObject().put("appointmentNotebook",JSONObject().put("fixture",JSONObject()))
        refusesWithoutMutation(p)
    }
    @Test fun anyHistoryOrPhotoBlocksReset() {
        listOf("responseLog","checkIns","journalEntries","memoryPhotos").forEach { key ->
            refusesWithoutMutation(JSONObject().put(key,JSONArray().put(JSONObject())))
        }
        listOf("responses","photos","medicationDetails").forEach { key ->
            refusesWithoutMutation(JSONObject().put(key,JSONObject().put("fixture",JSONObject())))
        }
    }
    @Test fun deviceRulesAndUnknownOrMalformedRecordsBlockReset() {
        listOf("accountability","nfcBindings","focusTasks").forEach { key ->
            refusesWithoutMutation(JSONObject().put(key,JSONObject().put("fixture",true)))
            refusesWithoutMutation(JSONObject().put(key,false))
        }
        refusesWithoutMutation(JSONObject().put("futureRecord",JSONArray()))
        refusesWithoutMutation(JSONObject().put("tasks",JSONObject()))
    }
    @Test fun emptyHistoryRootsDoNotPreventReset() {
        val d=JSONObject().put("tasks",JSONArray()).put("responses",JSONObject())
        importFixture(d)
        assertTrue(StarterReset.canReset(d))
        StarterReset.reset(d)
        assertFalse(StarterReset.hasSetup(d))
        assertEquals(0,d.getJSONArray("tasks").length())
        assertEquals(0,d.getJSONObject("responses").length())
    }
}
