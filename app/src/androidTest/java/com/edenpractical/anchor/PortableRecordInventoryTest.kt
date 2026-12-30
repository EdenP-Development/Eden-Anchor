package com.edenpractical.anchor

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PortableRecordInventoryTest {
    private fun rejects(source:JSONObject) {
        try {
            PortableRecordInventory.inspect(source)
            fail("Invalid root should be rejected")
        } catch (_:IllegalArgumentException) { }
    }

    @Test fun everyKnownPortableRootIsClassified() {
        val arrays=listOf("tasks","responseLog","checkIns","journalEntries","resourceShelf",
            "personalAnchors","memoryPhotos","customNotebooks")
        val objects=listOf("responses","photos","plan","medicationDetails",
            "appointmentNotebook","starterDrafts","starterPrompts")
        val data=JSONObject()
        arrays.forEach { data.put(it,JSONArray()) }
        objects.forEach { data.put(it,JSONObject()) }
        data.put("preferredName","Fixture").put("reminderTone","BALANCED").put("showConsistency",true)
        val before=data.toString()
        val result=PortableRecordInventory.inspect(data)
        assertEquals((arrays+objects+listOf("preferredName","reminderTone","showConsistency")).toSet(),result.recordKeys)
        assertTrue(result.setupKeys.isEmpty())
        assertEquals(before,data.toString())
    }

    @Test fun activeFeaturesAndOnboardingAreNotPortable() {
        val fields=setOf("accountability","nfcBindings","focusEnabled","focusTasks","focusPauseUntil",
            "balanceSelectedApps","memoryPhotoPreview","personalAnchorPreview","widgetShowProgress","guideSeen")
        val data=JSONObject()
        fields.forEach { data.put(it,true) }
        data.put("tasks",JSONArray())
        val result=PortableRecordInventory.inspect(data)
        assertEquals(setOf("tasks"),result.recordKeys)
        assertEquals(fields,result.setupKeys)
        assertTrue(PortableRecordInventory.portable.intersect(PortableRecordInventory.setupAgain).isEmpty())
    }

    @Test fun unrecognizedRootFailsClosed() {
        rejects(JSONObject().put("tasks",JSONArray()).put("futureRecord",JSONArray()))
        rejects(JSONObject().put("relaySession","fixture"))
    }

    @Test fun coercionAndMalformedScalarsAreRejected() {
        rejects(JSONObject().put("tasks",JSONObject()))
        rejects(JSONObject().put("photos",JSONArray()))
        rejects(JSONObject().put("showConsistency","true"))
        rejects(JSONObject().put("preferredName",123))
        rejects(JSONObject().put("preferredName","Fixture\nName"))
        rejects(JSONObject().put("reminderTone","UNKNOWN"))
        rejects(JSONObject().put("plan",JSONObject.NULL))
    }

    @Test fun emptyStoreHasNoRecordsOrSetupSettings() {
        val result=PortableRecordInventory.inspect(JSONObject())
        assertTrue(result.recordKeys.isEmpty())
        assertTrue(result.setupKeys.isEmpty())
    }
}
