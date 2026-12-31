package com.edenpractical.anchor

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

@RunWith(AndroidJUnit4::class)
class PortableSnapshotTest {
    private val date=LocalDate.parse("2026-01-02")
    private val first=Instant.parse("2026-01-02T01:00:00Z")
    private val phrase="fixture only phrase 1234".toCharArray()
    private fun fixture():JSONObject {
        val d=JSONObject()
        PreferredName.write(d,"Fixture")
        PersonalAnchors.setTone(d,ReminderTone.DIRECT)
        d.put("showConsistency",false)
        val med=DailyTask("fixture-med","Fixture medicine",8,30,TaskKind.MEDICATION,true)
        val check=DailyTask("fixture-check","Fixture check",10,0,TaskKind.CHECK_IN)
        PrivateStore.putTasks(d,listOf(med,check))
        MedicationDetails.write(d,med.id,MedicationInformation("Fixture dose","Fixture directions"))
        CheckInRecords.save(d,3,"Fixture mood",first,check,date)
        val bitmap=Bitmap.createBitmap(4,4,Bitmap.Config.ARGB_8888)
        val photo=try { requireNotNull(PhotoRecords.prepare(bitmap)) } finally { bitmap.recycle() }
        val photoId=PhotoRecords.add(d,photo)
        MemoryPhotos.add(d,photo,"Fixture memory")
        val event=JSONObject().put("status","TAKEN").put("time",first.toString()).put("title",med.title).put("photoId",photoId)
        d.getJSONObject("responses").put(med.key(date),event)
        d.getJSONArray("responseLog").put(JSONObject(event.toString()).put("occurrence",med.key(date)))
        RoutineAnswerNotes.update(d,med.key(date),first.toString(),"","Fixture context after a changed schedule")
        CustomNotebooks.write(d,CustomNotebook("fixture-book","Fixture book"))
        JournalEntries.write(d,JournalEntry("fixture-entry",NotebookKind.OTHER,"Fixture title","Unicode: 🐢\nFixture text",first,true,"fixture-book"))
        StarterPrompts.add(d,StarterPrompt("fixture-prompt",NotebookKind.OTHER,"Fixture idea","Fixture prompt","fixture-book"))
        StarterDrafts.add(d,StarterTask("fixture-draft",TaskKind.ROUTINE,"Fixture draft",hour=12,minute=0))
        ResourceShelf.write(d,SavedResource("fixture-resource",ResourceKind.ARTICLE,"Fixture resource","https://example.org","Fixture note",true))
        PersonalAnchors.write(d,PersonalAnchor("fixture-anchor",AnchorKind.MESSAGE,"Fixture anchor","Fixture body","Fixture author",true))
        SafetyField.entries.forEach { SafetyPlan.write(d,it,"Fixture plan note") }
        SupportPeople.write(d,SupportPerson("fixture-person","Fixture person",situations=setOf(SupportSituation.COMPANY)))
        AppointmentNotebook.write(d,NotebookAppointment("fixture-appointment","Fixture appointment",AppointmentKind.OTHER,
            LocalDateTime.parse("2026-01-02T12:00"),status=AppointmentStatus.DONE))
        // Device-specific preferences are deliberately not portable.
        PortableRecordInventory.setupAgain.forEach { d.put(it,"fixture excluded") }
        return d
    }

    @Test fun encryptedRoundTripPreservesEveryPortableRootAndExcludesSetup() {
        val d=fixture()
        val before=d.toString()
        val encrypted=PortableSnapshot.seal(d,phrase)
        val restored=PortableSnapshot.open(encrypted,phrase)
        assertEquals(PortableRecordInventory.portable,restored.keys().asSequence().toSet())
        PortableRecordInventory.portable.forEach { key ->
            assertEquals(d.get(key).toString(),restored.get(key).toString())
        }
        assertTrue(PortableRecordInventory.setupAgain.none(restored::has))
        assertEquals(before,d.toString())
        assertTrue(JournalEntries.read(restored).single().writeOnPaper)
        restored.remove("journalEntries")
        assertTrue(d.has("journalEntries"))
    }

    @Test fun emptySnapshotIsValidAndDetached() {
        val d=JSONObject()
        val bytes=PortableSnapshot.encode(d)
        try {
            val restored=PortableSnapshot.decode(bytes)
            assertEquals(0,restored.length())
            restored.put("preferredName","Fixture")
            assertEquals(0,d.length())
        } finally { bytes.fill(0) }
    }

    private fun reject(raw:String) {
        assertThrows(Exception::class.java) { PortableSnapshot.decode(raw.toByteArray(Charsets.UTF_8)) }
    }
    @Test fun duplicateKeysAndTrailingDataAreRejected() {
        reject("""{"schema":"eden-anchor-backup-v1","schema":"eden-anchor-backup-v1","records":{}}""")
        reject("""{"schema":"eden-anchor-backup-v1","records":{"plan":{"warning":"a","warning":"b"}}}""")
        reject("""{"schema":"eden-anchor-backup-v1","records":{}}{}""")
        reject("""{"schema":"eden-anchor-backup-v1","records":{},}""")
    }
    @Test fun unsupportedSchemasAndDeviceSettingsAreRejected() {
        reject("""{"schema":"eden-anchor-backup-v2","records":{}}""")
        reject("""{"schema":"eden-anchor-backup-v1","records":{"focusEnabled":true}}""")
        reject("""{"schema":"eden-anchor-backup-v1","records":{"unknown":[]}}""")
        reject("""{"schema":"eden-anchor-backup-v1","records":{},"extra":true}""")
        assertThrows(Exception::class.java) { PortableSnapshot.encode(JSONObject().put("unknown",true)) }
    }
    @Test fun rejectsCoercionNullAndNonstandardSyntax() {
        reject("""{"schema":"eden-anchor-backup-v1","records":{"showConsistency":"true"}}""")
        reject("""{"schema":"eden-anchor-backup-v1","records":{"preferredName":null}}""")
        reject("""{'schema':'eden-anchor-backup-v1','records':{}}""")
        reject("""{"schema":"eden-anchor-backup-v1","records":{/* comment */}}""")
        reject("""{"schema":"eden-anchor-backup-v1","records":{"checkIns":[{"mood":3.0,"time":"2026-01-02T01:00:00Z"}]}}""")
        reject("""{"schema":"eden-anchor-backup-v1","records":{"checkIns":[{"mood":03,"time":"2026-01-02T01:00:00Z"}]}}""")
    }
    @Test fun malformedUtf8AndInvalidUnicodeAreRejected() {
        assertThrows(Exception::class.java) { PortableSnapshot.decode(byteArrayOf(0xc3.toByte(),0x28)) }
        reject("""{"schema":"eden-anchor-backup-v1","records":{"preferredName":"\ud800"}}""")
        val raw="{\"schema\":\"eden-anchor-backup-v1\",\"records\":{\"preferredName\":\"A\nB\"}}"
        reject(raw)
    }
    @Test fun excessiveDepthAndInvalidRecordAreRejected() {
        reject("""{"schema":"eden-anchor-backup-v1","records":{"plan":{"warning":"""+"[".repeat(20)+"true"+"]".repeat(20)+"}}}")
        val d=fixture()
        d.getJSONArray("journalEntries").getJSONObject(0).put("notebookId","missing")
        assertThrows(Exception::class.java) { PortableSnapshot.encode(d) }
    }
    @Test fun wrongPassphraseAndCorruptedArchiveFailBeforeReturningRecords() {
        val archive=PortableSnapshot.seal(JSONObject().put("preferredName","Fixture"),phrase)
        assertThrows(Exception::class.java) { PortableSnapshot.open(archive,"wrong fixture passphrase".toCharArray()) }
        val changed=archive.copyOf().also { it[it.lastIndex]=(it.last().toInt() xor 1).toByte() }
        assertThrows(Exception::class.java) { PortableSnapshot.open(changed,phrase) }
        assertThrows(Exception::class.java) { PortableSnapshot.open(archive.copyOf(archive.size-1),phrase) }
    }
}
