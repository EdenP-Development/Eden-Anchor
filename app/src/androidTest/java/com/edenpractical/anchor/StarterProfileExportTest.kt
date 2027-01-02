package com.edenpractical.anchor

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.DayOfWeek

@RunWith(AndroidJUnit4::class)
class StarterProfileExportTest {
    @Test fun setupExportRoundTripsSelectedDataWithoutHistoryOrContactNumbers() {
        val data=JSONObject()
        PreferredName.write(data,"Synthetic")
        SafetyPlan.write(data,SafetyField.ACTIONS,"Example plan")
        SupportPeople.write(data,SupportPerson("person-private-id","Example","Friend",phone="5551234567"))
        val days=setOf(DayOfWeek.WEDNESDAY,DayOfWeek.THURSDAY)
        PrivateStore.putTasks(data,listOf(
            DailyTask("active-private-id","Example routine",14,15,TaskKind.ROUTINE,true,days),
            DailyTask("med-private-id","Example medication",9,0,TaskKind.MEDICATION,true)
        ))
        MedicationDetails.write(data,"med-private-id",MedicationInformation("Example dose","Synthetic instructions"))
        CustomNotebooks.write(data,CustomNotebook("private-notebook-id","Example notebook"))
        StarterPrompts.add(data,StarterPrompt("private-reference-id",NotebookKind.OTHER,"Example reference","Example text","private-notebook-id",true))
        data.put("responses",JSONObject().put("private-history-marker",true))
        data.put("circleCredentials",JSONObject().put("sensitive-marker","secret"))
        val before=data.toString()
        val exported=StarterProfileExport.build(data,StarterSection.entries.toSet()).toString(Charsets.UTF_8)
        assertEquals(before,data.toString())
        listOf("5551234567","private-history-marker","sensitive-marker","active-private-id","private-notebook-id","followUps").forEach {
            assertFalse(exported.contains(it))
        }
        val parsed=StarterProfiles.parse(exported)
        assertEquals("Synthetic",parsed.name)
        assertEquals("Example plan",parsed.plan[SafetyField.ACTIONS])
        assertEquals(days,parsed.tasks.first { it.kind==TaskKind.ROUTINE }.days)
        assertNull(parsed.tasks.first { it.kind==TaskKind.MEDICATION }.hour)
        assertTrue(parsed.prompts.single().reference)
        assertEquals(parsed.notebooks.single().id,parsed.prompts.single().notebookId)
        val destination=JSONObject()
        StarterProfiles.apply(destination,parsed,StarterSection.entries.toSet())
        assertTrue(PrivateStore.tasks(destination).isEmpty())
        assertEquals(2,StarterDrafts.read(destination).size)
        assertTrue(SupportPeople.read(destination).single().phone.isBlank())
        assertTrue(StarterPrompts.read(destination).single().reference)
        val nameOnly=JSONObject(StarterProfileExport.build(data,setOf(StarterSection.NAME)).toString(Charsets.UTF_8))
        assertEquals(setOf("schema","name"),nameOnly.keys().asSequence().toSet())
    }
    @Test fun blankOrOversizedSelectionFailsInsteadOfTruncating() {
        assertThrows(Exception::class.java) { StarterProfileExport.build(JSONObject(),setOf(StarterSection.NAME)) }
        val data=JSONObject()
        PrivateStore.putTasks(data,(0..40).map { n -> DailyTask("task-"+n,"Synthetic task "+n,9,0,TaskKind.ROUTINE,false) })
        assertThrows(Exception::class.java) { StarterProfileExport.build(data,setOf(StarterSection.TASKS)) }
    }
}
