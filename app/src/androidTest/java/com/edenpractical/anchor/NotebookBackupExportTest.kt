package com.edenpractical.anchor

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream

@RunWith(AndroidJUnit4::class)
class NotebookBackupExportTest {
    private fun phrase()="fixture only phrase 1234".toCharArray()

    @Test fun exportAuthenticatesAndLeavesOriginalUntouched() {
        val data=JSONObject().put("preferredName","Fixture").put("guideSeen",true)
        val before=data.toString()
        val password=phrase()
        val output=ByteArrayOutputStream()
        NotebookBackupExport.write(data,password) { output }
        assertTrue(password.all { it=='\u0000' })
        val archive=output.toByteArray()
        assertArrayEquals(byteArrayOf(69,65,66,75),archive.copyOfRange(0,4))
        val restored=PortableSnapshot.open(archive,phrase())
        assertEquals("Fixture",restored.getString("preferredName"))
        assertFalse(restored.has("guideSeen"))
        assertEquals(before,data.toString())
    }

    @Test fun invalidSnapshotNeverOpensSelectedDestination() {
        val password=phrase()
        var opened=false
        assertThrows(Exception::class.java) {
            NotebookBackupExport.write(JSONObject().put("unsupported",true),password) {
                opened=true;ByteArrayOutputStream()
            }
        }
        assertFalse(opened)
        assertTrue(password.all { it=='\u0000' })
    }

    @Test fun invalidPhraseNeverOpensSelectedDestination() {
        val password="too short".toCharArray()
        assertFalse(NotebookBackupExport.valid(password))
        assertFalse(NotebookBackupExport.valid(CharArray(16){' '}))
        assertFalse(NotebookBackupExport.valid("fixture only phrase 🐢".toCharArray()))
        assertTrue(NotebookBackupExport.valid(phrase()))
        var opened=false
        assertThrows(Exception::class.java) {
            NotebookBackupExport.write(JSONObject(),password) { opened=true;ByteArrayOutputStream() }
        }
        assertFalse(opened)
        assertTrue(password.all { it=='\u0000' })
    }

    @Test fun providerWriteFailureClosesStreamAndClearsPhrase() {
        val password=phrase()
        var closed=false
        assertThrows(IOException::class.java) {
            NotebookBackupExport.write(JSONObject(),password) {
                object:OutputStream() {
                    override fun write(b:Int) { throw IOException("Fixture failure") }
                    override fun close() { closed=true }
                }
            }
        }
        assertTrue(closed)
        assertTrue(password.all { it=='\u0000' })
    }

    @Test fun providerCloseFailureIsNotReportedAsSuccess() {
        val password=phrase()
        assertThrows(IOException::class.java) {
            NotebookBackupExport.write(JSONObject(),password) {
                object:ByteArrayOutputStream() {
                    override fun close() { throw IOException("Fixture close failure") }
                }
            }
        }
        assertTrue(password.all { it=='\u0000' })
    }
}
