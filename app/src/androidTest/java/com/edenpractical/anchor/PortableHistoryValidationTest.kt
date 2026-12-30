package com.edenpractical.anchor

import android.graphics.Bitmap
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class PortableHistoryValidationTest {
    private val day=LocalDate.parse("2026-01-02")
    private val first=Instant.parse("2026-01-02T01:00:00Z")
    private val second=Instant.parse("2026-01-02T02:00:00Z")
    private fun jpeg():ByteArray {
        val bitmap=Bitmap.createBitmap(4,4,Bitmap.Config.ARGB_8888)
        try { return requireNotNull(PhotoRecords.prepare(bitmap)) } finally { bitmap.recycle() }
    }
    private fun response(status:String,time:Instant=first)=JSONObject().put("status",status)
        .put("time",time.toString()).put("title","Fixture task")
    private fun reject(d:JSONObject) {
        val before=d.toString()
        assertThrows(IllegalArgumentException::class.java) { PortableNotebookValidation.validate(d) }
        assertEquals(before,d.toString())
    }
    @Test fun correctionHistoryAndDeletedTaskArePreserved() {
        val key="removed-fixture/"+day
        val a=response("UNSURE")
        val b=response("TAKEN",second).put("method","NFC_ASSISTED")
        val d=JSONObject().put("responses",JSONObject().put(key,b))
            .put("responseLog",JSONArray().put(JSONObject(a.toString()).put("occurrence",key))
                .put(JSONObject(b.toString()).put("occurrence",key)))
        val before=d.toString()
        PortableNotebookValidation.validate(d)
        assertEquals(before,d.toString())
        assertTrue(PrivateStore.tasks(d).isEmpty())
    }
    @Test fun linkedCheckInEditsAndAdHocCheckInsRemainValid() {
        val d=JSONObject()
        val t=DailyTask("fixture-check","Fixture",8,0,TaskKind.CHECK_IN)
        PrivateStore.putTasks(d,listOf(t))
        CheckInRecords.save(d,2,"Fixture first",first,t,day)
        CheckInRecords.save(d,4,"Fixture correction",second,t,day)
        CheckInRecords.save(d,3,"Fixture free check-in",second)
        PrivateStore.putTasks(d,emptyList())
        val before=d.toString()
        PortableNotebookValidation.validate(d)
        assertEquals(before,d.toString())
        assertEquals(2,d.getJSONArray("checkIns").length())
        assertEquals(1,d.getJSONArray("responseLog").length())
    }
    @Test fun photoPayloadsAndIntentionallyRemovedAttachmentsSurvive() {
        val d=JSONObject()
        val bytes=jpeg()
        val kept=PhotoRecords.add(d,bytes)
        val removed=PhotoRecords.add(d,bytes)
        val memory=MemoryPhotos.add(d,bytes,"Fixture memory")
        val key="fixture/"+day
        val a=response("COMPLETE").put("photoId",removed)
        val b=response("COMPLETE",second).put("photoId",kept)
        d.put("responses",JSONObject().put(key,b))
        d.put("responseLog",JSONArray().put(JSONObject(a.toString()).put("occurrence",key))
            .put(JSONObject(b.toString()).put("occurrence",key)))
        PhotoRecords.remove(d,removed)
        val before=d.toString()
        PortableNotebookValidation.validate(d)
        assertEquals(before,d.toString())
        assertFalse(PhotoRecords.exists(d,removed))
        assertArrayEquals(bytes,PhotoRecords.readBytes(d,kept))
        assertEquals(memory,MemoryPhotos.list(d).single().id)
    }
    @Test fun invalidOccurrenceStatusAndTimeAreRejected() {
        reject(JSONObject().put("responses",JSONObject().put("fixture/not-a-date",response("COMPLETE"))))
        reject(JSONObject().put("responses",JSONObject().put("fixture/"+day,response("UNKNOWN"))))
        reject(JSONObject().put("responses",JSONObject().put("fixture/"+day,response("COMPLETE").put("time","invalid"))))
        reject(JSONObject().put("responses",JSONObject().put("fixture/"+day,response("COMPLETE").put("photoId","../fixture"))))
    }
    @Test fun rejectsUnrecognizedFieldsMoodCoercionAndDuplicateLinkedCheckIn() {
        reject(JSONObject().put("checkIns",JSONArray().put(JSONObject().put("mood","3").put("time",first.toString()))))
        val x=JSONObject().put("mood",3).put("time",first.toString()).put("occurrence","fixture/"+day)
            .put("title","Fixture").put("note","Fixture note")
        reject(JSONObject().put("checkIns",JSONArray().put(x).put(JSONObject(x.toString()))))
        reject(JSONObject().put("checkIns",JSONArray().put(JSONObject(x.toString()).put("sendTo",true))))
    }
    @Test fun rejectsMalformedAndOversizedPhotoPayloads() {
        reject(JSONObject().put("photos",JSONObject().put("fixture","AAAA")))
        reject(JSONObject().put("photos",JSONObject().put("fixture","A".repeat(100000))))
        val pixels=Bitmap.createBitmap(641,1,Bitmap.Config.ARGB_8888)
        try {
            val stream=ByteArrayOutputStream()
            assertTrue(pixels.compress(Bitmap.CompressFormat.JPEG,80,stream))
            reject(JSONObject().put("photos",JSONObject().put("fixture",Base64.encodeToString(stream.toByteArray(),Base64.NO_WRAP))))
        } finally { pixels.recycle() }
        val bytes=jpeg()
        reject(JSONObject().put("photos",JSONObject().put("fixture",Base64.encodeToString(bytes.copyOf(bytes.size-2),Base64.NO_WRAP))))
    }
    @Test fun shelfAndAnchorWriterRecordsRemainIntact() {
        val d=JSONObject()
        ResourceShelf.write(d,SavedResource("fixture-resource",ResourceKind.ARTICLE,"Fixture","https://example.org","Fixture note",true))
        PersonalAnchors.write(d,PersonalAnchor("fixture-anchor",AnchorKind.MESSAGE,"Fixture","Fixture message","Fixture author",true))
        val before=d.toString()
        PortableNotebookValidation.validate(d)
        assertEquals(before,d.toString())
        assertFalse(PersonalAnchors.previewEnabled(d))
    }
    @Test fun rejectsUnsafeResourceAndDuplicateOrMalformedAnchor() {
        val resource=JSONObject().put("id","fixture").put("kind","ARTICLE").put("title","Fixture").put("url","file:///fixture")
        reject(JSONObject().put("resourceShelf",JSONArray().put(resource)))
        val anchor=JSONObject().put("id","fixture").put("kind","MESSAGE").put("title","Fixture").put("body","Fixture")
        reject(JSONObject().put("personalAnchors",JSONArray().put(anchor).put(JSONObject(anchor.toString()))))
        reject(JSONObject().put("personalAnchors",JSONArray().put(JSONObject(anchor.toString()).put("onToday","true"))))
    }
}
