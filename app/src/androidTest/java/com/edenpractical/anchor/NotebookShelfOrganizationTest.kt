package com.edenpractical.anchor

import android.content.Intent
import android.os.ParcelFileDescriptor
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
class NotebookShelfOrganizationTest {
    @Test fun customBookFirstWithCorrectCountAndAccessibleWriting() {
        val i=InstrumentationRegistry.getInstrumentation()
        val ctx=i.targetContext
        val store=PrivateStore(ctx)
        val before=store.read()
        val sample=JSONObject()
        val book=CustomNotebook("synthetic-book","Example notebook for longer thoughts")
        CustomNotebooks.write(sample,book)
        JournalEntries.write(sample,JournalEntry("custom-page",NotebookKind.OTHER,"Example custom page","Example text",Instant.now(),true,book.id))
        JournalEntries.write(sample,JournalEntry("ordinary-page",NotebookKind.DAILY,"Example daily page","Example daily text",Instant.now()))
        fun labels(v:View):List<TextView> = when(v) {
            is TextView -> listOf(v)
            is ViewGroup -> (0 until v.childCount).flatMap { labels(v.getChildAt(it)) }
            else -> emptyList()
        }
        try {
            store.write(sample)
            val a=i.startActivitySync(Intent(ctx,MainActivity::class.java).putExtra("anchor_tab","My notebooks").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    val shelf=labels(a.window.decorView)
                    fun locate(label:String)=shelf.indexOfFirst { it.text.toString()==label }
                    assertTrue(locate(book.name) in 0 until locate(NotebookKind.DAILY.label))
                    assertTrue(locate("All pages") in 0 until locate(book.name))
                    assertEquals(book.name+", 1 page",shelf[locate(book.name)].contentDescription.toString())
                    assertEquals(NotebookKind.DAILY.label+", 1 page",shelf[locate(NotebookKind.DAILY.label)].contentDescription.toString())
                    assertTrue(locate("+ New notebook")>=0)
                    assertTrue(locate("Write down later")>=0)
                }
                i.waitForIdleSync()
                ParcelFileDescriptor.AutoCloseInputStream(i.uiAutomation.executeShellCommand("screencap -p /data/local/tmp/anchor-notebook-shelf.png")).use { it.readBytes() }
                i.runOnMainSync {
                    (labels(a.window.decorView).first { it is Button&&it.text.toString()==book.name } as Button).performClick()
                    val opened=labels(a.window.decorView)
                    assertTrue(opened.any { it.text.toString()=="Example custom page" })
                    assertTrue(opened.none { it.text.toString()=="Example daily page" })
                    assertTrue(opened.any { it is Button&&it.text.toString()=="+ New page" })
                    (opened.first {it is Button&&it.text.toString()=="All notebooks"} as Button).performClick()
                    assertTrue(labels(a.window.decorView).any { it is Button&&it.text.toString()==book.name })
                    assertEquals(sample.toString(),store.read().toString())
                }
            } finally {i.runOnMainSync { a.finish() }}
        } finally {store.write(before)}
    }
    @Test fun referencesAreVisibleAndCountedWithoutInventingJournalEntries() {
        val i=InstrumentationRegistry.getInstrumentation()
        val ctx=i.targetContext
        val store=PrivateStore(ctx)
        val before=store.read()
        val sample=JSONObject()
        val book=CustomNotebook("reference-book","Example reference book")
        CustomNotebooks.write(sample,book)
        StarterPrompts.add(sample,StarterPrompt("ref",NotebookKind.OTHER,"Example reference page","Example draft body",book.id,true))
        StarterPrompts.add(sample,StarterPrompt("idea",NotebookKind.OTHER,"Example writing idea","Example question",book.id))
        fun labels(v:View):List<TextView> = when(v) {
            is TextView -> listOf(v)
            is ViewGroup -> (0 until v.childCount).flatMap { labels(v.getChildAt(it)) }
            else -> emptyList()
        }
        try {
            store.write(sample)
            val a=i.startActivitySync(Intent(ctx,MainActivity::class.java).putExtra("anchor_tab","My notebooks").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    val cover=labels(a.window.decorView).single { it is Button&&it.text.toString()==book.name }
                    assertEquals(book.name+", 1 page",cover.contentDescription.toString())
                    cover.performClick()
                    val opened=labels(a.window.decorView)
                    assertTrue(opened.any { it.text.toString()=="Reference pages" })
                    assertTrue(opened.any { it.text.toString()=="Example reference page" })
                    assertTrue(opened.any { it.text.toString()=="Example draft body" })
                    assertTrue(opened.any { it.text.toString()=="Writing ideas (1)" })
                    assertTrue(opened.any { it.text.toString()=="Read reference" })
                    assertTrue(JournalEntries.read(store.read()).isEmpty())
                    assertEquals(sample.toString(),store.read().toString())
                }
            } finally {i.runOnMainSync {a.finish()}}
        } finally {store.write(before)}
    }
}
