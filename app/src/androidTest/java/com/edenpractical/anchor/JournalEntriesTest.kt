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
    @Test fun localSearchMatchesTitleBodyAndNotebookWithoutChangingRecords() {
        val data=JSONObject()
        val n=CustomNotebook("synthetic-book","Example personal notebook")
        CustomNotebooks.write(data,n)
        val first=JournalEntry("a",NotebookKind.OTHER,"A Quiet Moment","Went outside for a walk",Instant.parse("2026-01-01T12:00:00Z"),true,n.id)
        val second=first.copy(id="b",kind=NotebookKind.DAILY,title="Daily page",body="Quiet breakfast",notebookId="",writeOnPaper=false)
        JournalEntries.write(data,first);JournalEntries.write(data,second)
        val before=data.toString()
        val all=JournalEntries.read(data)
        val books=CustomNotebooks.read(data)
        assertEquals(listOf(first),JournalEntries.search(all,books,"  QUIET    walk "))
        assertEquals(listOf(first),JournalEntries.search(all,books,"personal outside"))
        assertEquals(listOf(second),JournalEntries.search(all,books,"daily breakfast"))
        assertEquals(all,JournalEntries.search(all,books,"  "))
        assertTrue(JournalEntries.search(all,books,"not present").isEmpty())
        assertTrue(JournalEntries.search(listOf(second),books,"walk").isEmpty())
        assertEquals(before,data.toString())
    }
    @Test fun customNotebookRenameAndRemovalKeepsWriting() {
        val data=JSONObject()
        val n=CustomNotebook("notebook","Example notebook")
        CustomNotebooks.write(data,n)
        val a=JournalEntry("entry",NotebookKind.OTHER,"Title","Synthetic writing",Instant.parse("2026-01-01T12:00:00Z"),true,n.id)
        JournalEntries.write(data,a)
        StarterPrompts.add(data,StarterPrompt("prompt",NotebookKind.OTHER,"Idea","Synthetic prompt",n.id))
        CustomNotebooks.write(data,n.copy(name="Renamed notebook"))
        val restored=JSONObject(data.toString())
        assertEquals("Renamed notebook",CustomNotebooks.read(restored).single().name)
        assertEquals(a,JournalEntries.read(restored).single())
        CustomNotebooks.remove(restored,n.id)
        assertTrue(CustomNotebooks.read(restored).isEmpty())
        assertEquals(a.copy(notebookId=""),JournalEntries.read(restored).single())
        assertEquals("",StarterPrompts.read(restored).single().notebookId)
    }
    @Test fun starterNotebookImportsWithoutWritingHistory() {
        val raw="""{"schema":"eden-anchor-starter-v1","notebooks":[{"id":"one","name":"Example custom notebook"}],"prompts":[{"id":"idea","kind":"OTHER","title":"Example idea","prompt":"Synthetic text","notebookId":"one"}]}"""
        val p=StarterProfiles.parse(raw)
        val data=JSONObject()
        StarterProfiles.apply(data,p,setOf(StarterSection.JOURNAL))
        assertEquals("Example custom notebook",CustomNotebooks.read(data).single().name)
        assertEquals(CustomNotebooks.read(data).single().id,StarterPrompts.read(data).single().notebookId)
        assertTrue(JournalEntries.read(data).isEmpty())
        val snapshot=data.toString()
        StarterProfiles.apply(data,p,setOf(StarterSection.JOURNAL))
        assertEquals(snapshot,data.toString())
        assertThrows(Exception::class.java) { StarterProfiles.parse(raw.replace("\"notebookId\":\"one\"","\"notebookId\":\"missing\"")) }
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
                    find(activity.window.decorView,"All pages")!!.performClick()
                    assertNotNull(find(activity.window.decorView,"+ New page"))
                    assertNotNull(find(activity.window.decorView,"Open page"))
                    assertNotNull(find(activity.window.decorView,"I wrote it down"))
                }
                i.waitForIdleSync()
                ParcelFileDescriptor.AutoCloseInputStream(i.uiAutomation.executeShellCommand(
                    "screencap -p /data/local/tmp/anchor-journal.png")).use { it.readBytes() }
                i.runOnMainSync {
                    find(activity.window.decorView,"I wrote it down")!!.performClick()
                    assertFalse(JournalEntries.read(store.read()).single().writeOnPaper)
                    assertNotNull(find(activity.window.decorView,"Open page"))
                }
            } finally { i.runOnMainSync { activity.finish() } }
        } finally { store.write(prior) }
    }
    @Test fun customNotebookIsDirectlyReachableAndWritingStaysInIt() {
        val i=InstrumentationRegistry.getInstrumentation()
        val ctx=i.targetContext
        val store=PrivateStore(ctx)
        val prior=store.read()
        val drafts=JournalDraftStore(ctx)
        val priorDraft=drafts.read()
        val fixture=JSONObject()
        val custom=CustomNotebook("fixture-personal","Example personal notebook")
        CustomNotebooks.write(fixture,custom)
        StarterPrompts.add(fixture,StarterPrompt("fixture-idea",NotebookKind.OTHER,"Example idea","Fixture question",custom.id))
        val original=JournalEntry("fixture-original",NotebookKind.DAILY,"Other page","Unrelated writing",Instant.parse("2026-01-01T12:00:00Z"))
        JournalEntries.write(fixture,original)
        try {
            drafts.clear();store.write(fixture)
            val activity=i.startActivitySync(Intent(ctx,MainActivity::class.java)
                .putExtra("anchor_tab","Today").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            fun find(v:View,label:String):Button? {
                if(v is Button&&v.text.toString()==label)return v
                if(v is ViewGroup)for(n in 0 until v.childCount)find(v.getChildAt(n),label)?.let{return it}
                return null
            }
            fun rootNode():android.view.accessibility.AccessibilityNodeInfo {
                repeat(30) { i.uiAutomation.rootInActiveWindow?.let { return it };android.os.SystemClock.sleep(100) }
                error("No accessible window")
            }
            fun editorNodes(node:android.view.accessibility.AccessibilityNodeInfo):List<android.view.accessibility.AccessibilityNodeInfo> {
                val result=mutableListOf<android.view.accessibility.AccessibilityNodeInfo>()
                if(node.className?.toString()=="android.widget.EditText")result.add(node)
                for(n in 0 until node.childCount)node.getChild(n)?.let { result.addAll(editorNodes(it)) }
                return result
            }
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    find(activity.window.decorView,"Notebooks")!!.performClick()
                    assertNotNull(find(activity.window.decorView,custom.name))
                    assertNotNull(find(activity.window.decorView,"Find a page"))
                    find(activity.window.decorView,custom.name)!!.performClick()
                    assertNotNull(find(activity.window.decorView,"Find a page"))
                    assertNotNull(find(activity.window.decorView,"Writing ideas (1)"))
                    assertNull(find(activity.window.decorView,"Open page"))
                    find(activity.window.decorView,"+ New page")!!.performClick()
                }
                i.waitForIdleSync()
                val fields=editorNodes(rootNode())
                assertEquals(2,fields.size)
                val today=java.time.LocalDate.now().toEpochDay()
                assertTrue(listOf(today,today-1).any { fields[1].hintText?.toString()==WritingPrompts.journal(NotebookKind.OTHER,it) })
                assertTrue(fields[1].isShowingHintText)
                assertEquals(listOf(original),JournalEntries.read(store.read()))
                val argument=android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE
                assertTrue(fields[0].performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_TEXT,android.os.Bundle().apply{putCharSequence(argument,"Example page")}))
                assertTrue(fields[1].performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_TEXT,android.os.Bundle().apply{putCharSequence(argument,"First line\nSecond line")}))
                i.waitForIdleSync()
                fun clickDialog(label:String) {
                    repeat(30) {
                        val action=rootNode().findAccessibilityNodeInfosByText(label).firstOrNull { it.isClickable && it.text?.toString()?.equals(label,ignoreCase=true)==true }
                        if(action!=null) { assertTrue(action.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK));i.waitForIdleSync();return }
                        android.os.SystemClock.sleep(100)
                    }
                    error("Missing dialog action: "+label)
                }
                clickDialog("Cancel")
                clickDialog("Keep draft")
                assertEquals("First line\nSecond line",drafts.read()?.page?.body)
                assertEquals(listOf(original),JournalEntries.read(store.read()))
                i.runOnMainSync {
                    find(activity.window.decorView,"All notebooks")!!.performClick()
                    find(activity.window.decorView,"Continue writing")!!.performClick()
                }
                i.waitForIdleSync()
                val save=rootNode().findAccessibilityNodeInfosByText("Save page").first { it.isClickable }
                assertTrue(save.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))
                i.waitForIdleSync()
                assertNull(drafts.read())
                val pages=JournalEntries.read(store.read())
                assertTrue(pages.contains(original))
                val written=pages.single { it.notebookId==custom.id }
                assertEquals("Example page",written.title)
                assertEquals("First line\nSecond line",written.body)
                i.runOnMainSync {
                    assertNotNull(find(activity.window.decorView,"Open page"))
                    find(activity.window.decorView,"All notebooks")!!.performClick()
                    assertNotNull(find(activity.window.decorView,custom.name))
                }
            } finally { i.runOnMainSync { activity.finish() } }
        } finally { store.write(prior);if(priorDraft==null)drafts.clear()else drafts.write(priorDraft) }
    }

}
