package com.edenpractical.anchor

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PortableSchedulePlanValidationTest {
    private fun fixture():JSONObject {
        val d=JSONObject()
        PrivateStore.putTasks(d,listOf(
            DailyTask("fixture-med","Fixture medication",8,0,TaskKind.MEDICATION,true),
            DailyTask("fixture-routine","Fixture routine",9,30,TaskKind.ROUTINE),
            DailyTask("fixture-check","Fixture check-in",18,15,TaskKind.CHECK_IN)))
        MedicationDetails.write(d,"fixture-med",MedicationInformation("Fixture dose","Fixture instructions"))
        SafetyField.entries.forEach { SafetyPlan.write(d,it,"Synthetic plan note") }
        SupportPeople.write(d,SupportPerson("fixture-person","Fixture person","Friend",
            situations=setOf(SupportSituation.COMPANY,SupportSituation.ROUTINE),strengths="Synthetic strength",
            boundaries="Synthetic limit",availability="Synthetic availability"))
        d.getJSONObject("plan").put("contacts","Synthetic legacy note").put("supportPhone","")
        return d
    }
    private fun reject(d:JSONObject) {
        try { PortableNotebookValidation.validate(d);fail("Invalid record accepted") }
        catch (_:IllegalArgumentException) { }
    }
    @Test fun actualWriterRecordsPassWithoutMutationOrSharing() {
        val d=fixture()
        val before=d.toString()
        PortableNotebookValidation.validate(d)
        assertEquals(before,d.toString())
        assertEquals(3,PrivateStore.tasks(d).size)
        assertEquals("Fixture instructions",MedicationDetails.read(d,"fixture-med").directions)
        assertEquals(setOf(SupportSituation.COMPANY,SupportSituation.ROUTINE),SupportPeople.read(d).single().situations)
        assertFalse(d.has("accountability"))
    }
    @Test fun oldOptionalFieldsAndLongLegacyNotesRemainValid() {
        val d=fixture()
        d.getJSONArray("tasks").getJSONObject(0).remove("followUps")
        d.getJSONObject("plan").put("warning","x".repeat(4000))
        PortableNotebookValidation.validate(d)
        assertEquals(4000,d.getJSONObject("plan").getString("warning").length)
    }
    @Test fun rejectsDuplicateTaskAndBadTimeOrBoolean() {
        val d=fixture()
        val tasks=d.getJSONArray("tasks")
        tasks.put(JSONObject(tasks.getJSONObject(0).toString()))
        reject(d)
        val t=fixture()
        t.getJSONArray("tasks").getJSONObject(0).put("hour","8")
        reject(t)
        val f=fixture()
        f.getJSONArray("tasks").getJSONObject(0).put("followUps",1)
        reject(f)
    }
    @Test fun rejectsOrphanMedicationAndRoutineMedicationDetails() {
        val d=fixture()
        d.getJSONObject("medicationDetails").put("missing",JSONObject().put("dose","Synthetic").put("directions",""))
        reject(d)
        val p=fixture()
        p.getJSONObject("medicationDetails").put("fixture-routine",JSONObject().put("dose","Synthetic").put("directions",""))
        reject(p)
    }
    @Test fun rejectsUnsupportedPlanBehaviorAndInvalidSupportRoles() {
        val d=fixture()
        d.getJSONObject("plan").put("automaticContact",true)
        reject(d)
        val p=fixture()
        p.getJSONObject("plan").getJSONArray("people").getJSONObject(0).put("situations",JSONArray().put("UNKNOWN"))
        reject(p)
        val dup=fixture()
        val people=dup.getJSONObject("plan").getJSONArray("people")
        people.put(JSONObject(people.getJSONObject(0).toString()))
        reject(dup)
    }
}
