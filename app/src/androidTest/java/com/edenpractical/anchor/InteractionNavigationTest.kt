package com.edenpractical.anchor

import android.app.AlertDialog
import android.content.Intent
import android.view.Gravity
import android.view.WindowManager
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class InteractionNavigationTest {
    private fun labels(v:View):List<TextView> = when(v) {
        is TextView -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { labels(v.getChildAt(it)) }
        else -> emptyList()
    }
    private fun find(v:View,label:String)=labels(v).firstOrNull { it.text.toString()==label }
    @Test fun notebookNavigationAdaptsToActualLabelWidth() {
        assertEquals("Journal",AnchorLayout.notebookTabLabel(72f,86f))
        assertEquals("Notebooks",AnchorLayout.notebookTabLabel(90f,86f))
        val i=InstrumentationRegistry.getInstrumentation()
        val a=i.startActivitySync(Intent(i.targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            i.waitForIdleSync()
            i.runOnMainSync {
                val nav=labels(a.window.decorView).first { it is Button && it.contentDescription?.toString()?.startsWith("Notebooks")==true }
                assertEquals(1,nav.maxLines)
                assertTrue(nav.text.toString() in listOf("Notebooks","Journal"))
            }
        } finally {i.runOnMainSync {a.finish()}}
    }
    @Test fun choiceSheetKeepsNativeSelectionAndCancelAndHonorsPrivacy() {
        val i=InstrumentationRegistry.getInstrumentation()
        val ctx=i.targetContext
        val prior=ScreenPrivacy.allows(ctx)
        val a=i.startActivitySync(Intent(ctx,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        var picked=-1
        try {
            i.waitForIdleSync()
            i.runOnMainSync {
                ScreenPrivacy.setAllowed(ctx,false)
                val sheet=ChoiceSheet.show(a,AlertDialog.Builder(a).setTitle("Synthetic choices")
                    .setItems(arrayOf("First","Second")){_,index->picked=index}
                    .setNegativeButton("Not now",null))
                try {
                    assertEquals(Gravity.BOTTOM,sheet.window!!.attributes.gravity and Gravity.VERTICAL_GRAVITY_MASK)
                    assertTrue((sheet.window!!.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE)!=0)
                    assertEquals(2,sheet.listView.adapter.count)
                    sheet.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
                    assertEquals(-1,picked)
                } finally {sheet.dismiss()}
                val next=ChoiceSheet.show(a,AlertDialog.Builder(a).setTitle("Synthetic choices")
                    .setItems(arrayOf("First","Second")){_,index->picked=index})
                try {
                    next.listView.performItemClick(next.listView.adapter.getView(1,null,next.listView),1,1)
                } finally {next.dismiss()}
                // Native AlertDialog posts its click callback; verify on the following UI turn below.
            }
            i.waitForIdleSync()
            assertEquals(1,picked)
        } finally {
            ScreenPrivacy.setAllowed(ctx,prior)
            i.runOnMainSync {a.finish()}
        }
    }
    @Test fun historyFiltersChangeOnlyTheVisibleRecords() {
        val i=InstrumentationRegistry.getInstrumentation()
        val ctx=i.targetContext
        val store=PrivateStore(ctx)
        val prior=store.read()
        val now=Instant.now().toString()
        val fixture=JSONObject()
            .put("responseLog",JSONArray().put(JSONObject().put("title","Synthetic routine entry").put("status","COMPLETE").put("time",now)))
            .put("checkIns",JSONArray().put(JSONObject().put("title","Synthetic check-in entry").put("mood",3).put("time",now)))
        try {
            store.write(fixture)
            val a=i.startActivitySync(Intent(ctx,MainActivity::class.java).putExtra("anchor_tab","History").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    fun named(label:String)=find(a.window.decorView,label)
                    assertNotNull(named("Synthetic routine entry"))
                    assertNotNull(named("Synthetic check-in entry"))
                    assertSame(named("Synthetic routine entry")!!.parent,named("Synthetic check-in entry")!!.parent)
                    val check=named("Check-ins") as Button
                    check.performClick()
                    assertTrue(check.isSelected)
                    assertNull(named("Synthetic routine entry"))
                    assertNotNull(named("Synthetic check-in entry"))
                    val routine=named("Routine") as Button
                    routine.performClick()
                    assertTrue(routine.isSelected)
                    assertFalse(check.isSelected)
                    assertNotNull(named("Synthetic routine entry"))
                    assertNull(named("Synthetic check-in entry"))
                    (named("All") as Button).performClick()
                    assertNotNull(named("Synthetic routine entry"))
                    assertNotNull(named("Synthetic check-in entry"))
                    assertEquals(fixture.toString(),store.read().toString())
                }
            } finally {i.runOnMainSync {a.finish()}}
        } finally {store.write(prior)}
    }
    @Test fun notebookWritingAndPaperQueueAreNearTheTop() {
        val i=InstrumentationRegistry.getInstrumentation()
        val ctx=i.targetContext
        val store=PrivateStore(ctx)
        val prior=store.read()
        val fixture=JSONObject()
        JournalEntries.write(fixture,JournalEntry("paper-queue-test",NotebookKind.DAILY,"Synthetic paper page","A synthetic note",Instant.now(),true))
        try {
            store.write(fixture)
            val a=i.startActivitySync(Intent(ctx,MainActivity::class.java).putExtra("anchor_tab","My notebooks").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    val shelf=labels(a.window.decorView)
                    fun index(label:String)=shelf.indexOfFirst { it.text.toString()==label }
                    assertTrue(index("Write a page") in 0 until index("Your notebooks"))
                    assertTrue(index("Write down later") in 0 until index("Your notebooks"))
                    (shelf[index("Write down later")] as Button).performClick()
                    assertNotNull(find(a.window.decorView,"Synthetic paper page"))
                    assertNotNull(find(a.window.decorView,"I wrote it down"))
                    assertEquals(fixture.toString(),store.read().toString())
                }
            } finally {i.runOnMainSync {a.finish()}}
        } finally {store.write(prior)}
    }
}
