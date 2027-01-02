package com.edenpractical.anchor

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalDateTime

@RunWith(AndroidJUnit4::class)
class PortableNotebookValidationTest {
    private fun validRecords():JSONObject {
        val d=JSONObject()
        CustomNotebooks.write(d,CustomNotebook("fixture-book","Fixture notebook"))
        JournalEntries.write(d,JournalEntry("fixture-entry",NotebookKind.OTHER,"Fixture title","Synthetic text",
            Instant.parse("2026-01-02T03:04:05Z"),true,"fixture-book"))
        StarterPrompts.add(d,StarterPrompt("fixture-prompt",NotebookKind.OTHER,"Synthetic idea","Synthetic prompt","fixture-book"))
        AppointmentStatus.entries.forEach { status ->
            AppointmentNotebook.write(d,NotebookAppointment("fixture-"+status.name,"Fixture appointment",AppointmentKind.OTHER,
                LocalDateTime.parse("2026-01-02T03:04"),"Fixture place","Fixture note",status))
        }
        StarterDrafts.add(d,StarterTask("fixture-routine",TaskKind.ROUTINE,"Fixture routine",hour=9,minute=30))
        StarterDrafts.add(d,StarterTask("fixture-med",TaskKind.MEDICATION,"Fixture medication"))
        return d
    }
    private fun reject(d:JSONObject) {
        try { PortableNotebookValidation.validate(d);fail("Invalid record accepted") }
        catch (_:IllegalArgumentException) { }
    }
    @Test fun writerProducedRecordsRemainUnchanged() {
        val d=validRecords()
        val before=d.toString()
        PortableNotebookValidation.validate(d)
        assertEquals(before,d.toString())
        assertTrue(JournalEntries.read(d).single().writeOnPaper)
        assertEquals("fixture-book",JournalEntries.read(d).single().notebookId)
        assertEquals("fixture-book",StarterPrompts.read(d).single().notebookId)
        assertEquals(AppointmentStatus.entries.toSet(),AppointmentNotebook.read(d).map { it.status }.toSet())
        assertTrue(PrivateStore.tasks(d).isEmpty())
    }
    @Test fun emptyAndLegacyOptionalFieldsRemainValid() {
        PortableNotebookValidation.validate(JSONObject())
        val d=JSONObject().put("journalEntries",JSONArray().put(JSONObject().put("id","fixture-old")
            .put("kind","DAILY").put("body","Fixture text").put("created","2026-01-02T03:04:05Z")))
        val before=d.toString()
        PortableNotebookValidation.validate(d)
        assertEquals(before,d.toString())
    }
    @Test fun rejectsUnknownFieldsAndCoercion() {
        val d=validRecords()
        d.getJSONArray("journalEntries").getJSONObject(0).put("writeOnPaper","true")
        reject(d)
        val p=validRecords()
        p.getJSONObject("starterPrompts").getJSONObject("fixture-prompt").put("futureField","fixture")
        reject(p)
    }
    @Test fun rejectsOrphansAndDuplicateNotebooks() {
        val d=validRecords().put("customNotebooks",JSONArray())
        reject(d)
        val p=validRecords()
        p.getJSONObject("starterPrompts").getJSONObject("fixture-prompt").put("notebookId","missing")
        reject(p)
        val dup=validRecords()
        dup.getJSONArray("customNotebooks").put(JSONObject().put("id","other").put("name","Fixture notebook"))
        reject(dup)
    }
    @Test fun rejectsDuplicateJournalIdAndInvalidDate() {
        val d=validRecords()
        val entries=d.getJSONArray("journalEntries")
        entries.put(JSONObject(entries.getJSONObject(0).toString()))
        reject(d)
        val p=validRecords()
        p.getJSONArray("journalEntries").getJSONObject(0).put("created","not-a-date")
        reject(p)
    }
    @Test fun rejectsInvalidAppointmentAndDraftTime() {
        val d=validRecords()
        d.getJSONObject("appointmentNotebook").getJSONObject("fixture-PLANNED").put("whenLocal","2026-01-02T03:04:05")
        reject(d)
        val p=validRecords()
        p.getJSONObject("starterDrafts").getJSONObject("fixture-routine").put("hour",25)
        reject(p)
        val m=validRecords()
        m.getJSONObject("starterDrafts").getJSONObject("fixture-med").put("hour",8).put("minute",0)
        reject(m)
    }
    @Test fun rejectsOversizeCollectionRatherThanTruncating() {
        val d=validRecords()
        val a=d.getJSONArray("customNotebooks")
        repeat(CustomNotebooks.LIMIT) { a.put(JSONObject().put("id","fixture-"+it).put("name","Notebook "+it)) }
        reject(d)
    }
    @Test fun referenceFlagIsStrictAndBackwardCompatible() {
        val d=JSONObject()
        val p=StarterPrompt("reference",NotebookKind.OTHER,"Reference","Draft text",reference=true)
        StarterPrompts.add(d,p)
        PortableNotebookValidation.validate(d)
        assertTrue(StarterPrompts.read(d).single().reference)
        val row=d.getJSONObject("starterPrompts").getJSONObject("reference")
        row.put("reference","true")
        assertThrows(Exception::class.java){PortableNotebookValidation.validate(d)}
        row.remove("reference")
        PortableNotebookValidation.validate(d)
        assertFalse(StarterPrompts.read(d).single().reference)
    }
}
