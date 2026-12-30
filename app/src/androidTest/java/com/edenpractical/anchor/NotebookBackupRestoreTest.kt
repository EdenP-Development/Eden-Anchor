package com.edenpractical.anchor

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.InputStream

@RunWith(AndroidJUnit4::class)
class NotebookBackupRestoreTest {
    private fun phrase()="fixture only phrase 1234".toCharArray()
    private fun fixture():JSONObject=JSONObject().apply {
        PreferredName.write(this,"Fixture")
        PrivateStore.putTasks(this,listOf(DailyTask("fixture-med","Fixture medicine",8,30,TaskKind.MEDICATION,true)))
        put("guideSeen",true)
        put("focusEnabled",true)
    }
    private fun archive()=PortableSnapshot.seal(fixture(),phrase())

    @Test fun authenticatePreviewAndRestoreExactTaskWithoutSetupPermissions() {
        val password=phrase()
        val opened=NotebookBackupRestore.open(password) { ByteArrayInputStream(archive()) }
        assertTrue(password.all { it=='\u0000' })
        assertEquals(1,opened.tasks)
        assertEquals(1,opened.medicationTasks)
        val empty=JSONObject().put("guideSeen",true)
        val restored=opened.replacement(empty)
        assertEquals("Fixture",restored.getString("preferredName"))
        assertEquals(PrivateStore.tasks(fixture()),PrivateStore.tasks(restored))
        assertTrue(restored.getBoolean("guideSeen"))
        assertTrue(NotebookBackupRestore.remindersPaused(restored))
        assertFalse(restored.has("focusEnabled"))
        assertEquals(1,empty.length())
        val roundtrip=PortableSnapshot.open(PortableSnapshot.seal(restored,phrase()),phrase())
        assertFalse(roundtrip.has(NotebookBackupRestore.REVIEW_KEY))
    }

    @Test fun previewNeverReplacesExistingOrEvenUnknownRecords() {
        val opened=NotebookBackupRestore.open(phrase()) { ByteArrayInputStream(archive()) }
        listOf(fixture(),JSONObject().put("tasks",org.json.JSONArray()),
            JSONObject().put("unknown",true),JSONObject().put("guideSeen","true")).forEach {
            val before=it.toString()
            assertFalse(NotebookBackupRestore.canRestore(it))
            assertThrows(Exception::class.java){opened.replacement(it)}
            assertEquals(before,it.toString())
        }
        assertTrue(NotebookBackupRestore.canRestore(JSONObject()))
    }

    @Test fun wrongPhraseAndTamperedArchiveNeverCreatePreview() {
        val bytes=archive()
        val wrong="different fixture phrase".toCharArray()
        assertThrows(Exception::class.java) {
            NotebookBackupRestore.open(wrong) { ByteArrayInputStream(bytes) }
        }
        assertTrue(wrong.all { it=='\u0000' })
        bytes[bytes.lastIndex]=(bytes.last().toInt() xor 1).toByte()
        val password=phrase()
        assertThrows(Exception::class.java) {
            NotebookBackupRestore.open(password) { ByteArrayInputStream(bytes) }
        }
        assertTrue(password.all { it=='\u0000' })
    }

    @Test fun oversizedProviderStreamIsClosedAndRejected() {
        val password=phrase()
        var closed=false
        var remaining=PortableBackup.MAX_ARCHIVE+1
        assertThrows(Exception::class.java) {
            NotebookBackupRestore.open(password) {
                object:InputStream() {
                    override fun read():Int=error("Unexpected single byte read")
                    override fun read(b:ByteArray,off:Int,len:Int):Int {
                        if(remaining==0)return -1
                        val count=minOf(remaining,len);remaining-=count;return count
                    }
                    override fun close() { closed=true }
                }
            }
        }
        assertTrue(closed)
        assertTrue(password.all { it=='\u0000' })
    }

    @Test fun pauseIsPersistentAndFailsClosed() {
        val data=JSONObject()
        assertFalse(NotebookBackupRestore.remindersPaused(data))
        data.put(NotebookBackupRestore.REVIEW_KEY,true)
        assertTrue(NotebookBackupRestore.remindersPaused(JSONObject(data.toString())))
        data.put(NotebookBackupRestore.REVIEW_KEY,"false")
        assertTrue(NotebookBackupRestore.remindersPaused(data))
        data.remove(NotebookBackupRestore.REVIEW_KEY)
        assertFalse(NotebookBackupRestore.remindersPaused(data))
    }

    @Test fun blankCopyDoesNotReplaceAnything() {
        val bytes=PortableSnapshot.seal(JSONObject(),phrase())
        val opened=NotebookBackupRestore.open(phrase()) { ByteArrayInputStream(bytes) }
        assertFalse(opened.hasRecords)
        assertThrows(Exception::class.java){opened.replacement(JSONObject())}
    }
}
