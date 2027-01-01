package com.edenpractical.anchor

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class CompactNotebookShelfTest {
    private fun labels(view:View):List<TextView> = when(view) {
        is TextView -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { labels(view.getChildAt(it)) }
        else -> emptyList()
    }

    @Test fun compactEmptyCoversRetainAccessibleCountsAndAllBooks() {
        val i=InstrumentationRegistry.getInstrumentation()
        val ctx=i.targetContext
        val store=PrivateStore(ctx)
        val previous=store.read()
        val fixture=JSONObject()
        val empty=CustomNotebook("empty","A synthetic notebook with a long name that still needs room to wrap")
        val populated=CustomNotebook("populated","Synthetic populated notebook")
        CustomNotebooks.write(fixture,empty)
        CustomNotebooks.write(fixture,populated)
        val entry=JournalEntry("page",NotebookKind.OTHER,"Synthetic page","Example text",Instant.parse("2026-12-30T12:00:00Z"),notebookId=populated.id)
        JournalEntries.write(fixture,entry)
        try {
            store.write(fixture)
            val activity=i.startActivitySync(Intent(ctx,MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("anchor_tab","My notebooks"))
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    fun current()=labels(activity.window.decorView)
                    fun book(name:String)=current().single { it is Button && it.text.toString()==name }
                    val emptyButton=book(empty.name)
                    val populatedButton=book(populated.name)
                    assertEquals(empty.name+", 0 pages",emptyButton.contentDescription.toString())
                    assertEquals(populated.name+", 1 page",populatedButton.contentDescription.toString())
                    assertEquals(1,(emptyButton.parent as ViewGroup).childCount)
                    val populatedCover=populatedButton.parent as ViewGroup
                    assertEquals(2,populatedCover.childCount)
                    val count=labels(populatedCover).single { it.text.toString()=="1 page" }
                    assertFalse(current().any { it.text.toString()=="No pages yet" })
                    assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO,count.importantForAccessibility)
                    for(kind in NotebookKind.entries)assertTrue(book(kind.label).isEnabled)
                    count.performClick()
                    assertTrue(current().any { it.text.toString()==entry.title })
                    book("All notebooks").performClick()
                    book(empty.name).performClick()
                    assertTrue(current().any { it.text.toString()==empty.name })
                    assertFalse(current().any { it.text.toString()==entry.title })
                    book("All notebooks").performClick()
                    assertEquals(listOf(empty,populated),CustomNotebooks.read(store.read()))
                    assertEquals(listOf(entry),JournalEntries.read(store.read()))
                }
            } finally { i.runOnMainSync { activity.finish() };i.waitForIdleSync() }
        } finally { store.write(previous) }
    }
}
