package com.edenpractical.anchor

import android.content.Intent
import android.os.ParcelFileDescriptor
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class JournalEntriesTest {
    @Test fun createEditPaperAndDeletePreserveUnrelatedRecords() {
        val original=JSONObject().put("unrelated","example")
        assertTrue(JournalEntries.read(original).isEmpty())
        val a=JournalEntry("a",NotebookKind.SELF,"A title","Sample reflection",Instant.parse("2026-01-01T12:00:00Z"),true)
        val b=a.copy(id="b",kind=NotebookKind.GOALS,body="Example goal",writeOnPaper=false)
        JournalEntries.write(original,a);JournalEntries.write(original,b)
        val roundtrip=JSONObject(original.toString())
        assertEquals(listOf(a,b),JournalEntries.read(roundtrip))
        JournalEntries.write(roundtrip,a.copy(body="Edited example"))
        JournalEntries.paper(roundtrip,"a",false)
        assertEquals(a.copy(body="Edited example",writeOnPaper=false),JournalEntries.read(roundtrip).first())
        assertFalse(JournalEntries.valid(a.copy(body=" ")))
        assertFalse(JournalEntries.valid(a.copy(body="a".repeat(JournalEntries.MAX_BODY+1))))
        assertFalse(JournalEntries.valid(a.copy(title="a".repeat(JournalEntries.MAX_TITLE+1))))
        JournalEntries.remove(roundtrip,"a")
        assertEquals(listOf(b),JournalEntries.read(roundtrip))
        assertEquals("example",roundtrip.getString("unrelated"))
    }
    @Test fun journalNavigationAndPaperBookmark() {
        val i=InstrumentationRegistry.getInstrumentation()
        val ctx=i.targetContext
        val store=PrivateStore(ctx)
        val prior=store.read()
        val fixture=JSONObject()
        val entry=JournalEntry("test-journal",NotebookKind.GOOD,"A nice moment","Synthetic journal example.",Instant.parse("2026-01-01T12:00:00Z"),true)
        JournalEntries.write(fixture,entry)
        try {
            store.write(fixture)
            val activity=i.startActivitySync(Intent(ctx,MainActivity::class.java)
                .putExtra("anchor_tab","History").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            fun find(v:View,label:String):Button? {
                if(v is Button && v.text.toString()==label)return v
                if(v is ViewGroup) for(n in 0 until v.childCount)find(v.getChildAt(n),label)?.let{return it}
                return null
            }
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    find(activity.window.decorView,"My notebooks")!!.performClick()
                    assertNotNull(find(activity.window.decorView,"+ Write something"))
                    assertNotNull(find(activity.window.decorView,"Open entry"))
                    assertNotNull(find(activity.window.decorView,"I wrote it down"))
                }
                i.waitForIdleSync()
                ParcelFileDescriptor.AutoCloseInputStream(i.uiAutomation.executeShellCommand(
                    "screencap -p /data/local/tmp/anchor-journal.png")).use { it.readBytes() }
                i.runOnMainSync {
                    find(activity.window.decorView,"I wrote it down")!!.performClick()
                    assertFalse(JournalEntries.read(store.read()).single().writeOnPaper)
                    assertNotNull(find(activity.window.decorView,"Open entry"))
                }
            } finally { i.runOnMainSync { activity.finish() } }
        } finally { store.write(prior) }
    }
}
