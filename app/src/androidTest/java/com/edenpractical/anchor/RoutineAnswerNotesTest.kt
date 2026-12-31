package com.edenpractical.anchor

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class RoutineAnswerNotesTest {
    private val task=DailyTask("fixture-routine","Fixture routine",8,0,TaskKind.ROUTINE)
    private val key=task.key(LocalDate.parse("2026-01-02"))
    private val first="2026-01-02T13:00:00Z"
    private val latest="2026-01-02T14:00:00Z"
    private fun event(status:String,time:String)=JSONObject().put("status",status).put("time",time).put("title",task.title)
    private fun fixture():JSONObject {
        val current=event("COMPLETE",latest)
        val log=JSONArray().put(event("SKIPPED",first).put("occurrence",key).put("note","Earlier answer"))
            .put(JSONObject(current.toString()).put("occurrence",key))
        return JSONObject().put("responses",JSONObject().put(key,current)).put("responseLog",log)
    }
    @Test fun editAndRemoveOnlyLatestAnswerContext() {
        val d=fixture()
        assertTrue(RoutineAnswerNotes.canEdit(d,key))
        RoutineAnswerNotes.update(d,key,latest,"","I got back later than planned.")
        val current=d.getJSONObject("responses").getJSONObject(key)
        val log=d.getJSONArray("responseLog")
        assertEquals("I got back later than planned.",current.getString("note"))
        assertEquals(current.getString("note"),log.getJSONObject(1).getString("note"))
        assertEquals("Earlier answer",log.getJSONObject(0).getString("note"))
        assertEquals("COMPLETE",current.getString("status"))
        assertEquals(latest,current.getString("time"))
        assertEquals(2,log.length())
        RoutineAnswerNotes.update(d,key,latest,"I got back later than planned.","")
        assertFalse(current.has("note"));assertFalse(log.getJSONObject(1).has("note"))
        assertEquals("Earlier answer",log.getJSONObject(0).getString("note"))
    }
    @Test fun staleMissingAndOversizeNotesCannotAlterRecords() {
        val d=fixture();val before=d.toString()
        assertThrows(Exception::class.java) { RoutineAnswerNotes.update(d,key,first,"","Stale") }
        assertThrows(Exception::class.java) { RoutineAnswerNotes.update(d,key,latest,"Different","Stale") }
        assertThrows(Exception::class.java) { RoutineAnswerNotes.update(d,key,latest,"","x".repeat(501)) }
        assertThrows(Exception::class.java) { RoutineAnswerNotes.update(d,"missing",latest,"","Missing") }
        assertEquals(before,d.toString())
        d.getJSONArray("responseLog").put(event("SKIPPED",first).put("occurrence",key))
        assertFalse(RoutineAnswerNotes.canEdit(d,key))
    }
    @Test fun optionalBackupNoteIsBoundedAndMustBeText() {
        val d=fixture()
        RoutineAnswerNotes.update(d,key,latest,"","x".repeat(500))
        PortableNotebookValidation.validate(d)
        d.getJSONObject("responses").getJSONObject(key).put("note",501)
        assertThrows(Exception::class.java) { PortableNotebookValidation.validate(d) }
        d.getJSONObject("responses").getJSONObject(key).put("note","x".repeat(501))
        assertThrows(Exception::class.java) { PortableNotebookValidation.validate(d) }
    }
}
