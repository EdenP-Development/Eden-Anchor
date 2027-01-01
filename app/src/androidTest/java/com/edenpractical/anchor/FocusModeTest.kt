package com.edenpractical.anchor

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.ZonedDateTime

@RunWith(AndroidJUnit4::class)
class FocusModeTest {
    private val now=ZonedDateTime.parse("2026-12-29T10:00:00Z")
    private val early=DailyTask("focus-early","Example routine",8,0,TaskKind.ROUTINE)
    private val late=DailyTask("focus-late","Example check-in",20,0,TaskKind.CHECK_IN)
    private fun fixture()=JSONObject().also { PrivateStore.putTasks(it,listOf(early,late)) }
    @Test fun offByDefaultAndOnlyChosenDueTasks() {
        val data=fixture()
        assertFalse(FocusMode.enabled(data))
        FocusMode.select(data,early.id,true)
        assertTrue(FocusMode.due(data,now).isEmpty())
        FocusMode.setEnabled(data,true)
        FocusMode.select(data,late.id,true)
        assertEquals(listOf(early.id),FocusMode.due(data,now).map { it.id })
        FocusMode.select(data,early.id,false)
        assertTrue(FocusMode.due(data,now).isEmpty())
    }
    @Test fun pauseExpiresAndCanBeEndedOrDisabled() {
        val data=fixture()
        FocusMode.select(data,early.id,true)
        FocusMode.setEnabled(data,true)
        FocusMode.pause(data,now)
        assertTrue(FocusMode.due(data,now.plusMinutes(29)).isEmpty())
        assertEquals(1,FocusMode.due(data,now.plusMinutes(30)).size)
        FocusMode.pause(data,now)
        FocusMode.resume(data)
        assertEquals(1,FocusMode.due(data,now).size)
        FocusMode.setEnabled(data,false)
        assertTrue(FocusMode.due(data,now).isEmpty())
        assertTrue(FocusMode.selected(data,early.id))
    }
    @Test fun responseAndRemovalClearDueQueueWithoutChangingHistory() {
        val data=fixture()
        FocusMode.setEnabled(data,true);FocusMode.select(data,early.id,true)
        val response=JSONObject().put("status","SKIPPED")
        data.put("responses",JSONObject().put(early.key(now.toLocalDate()),response))
        assertTrue(FocusMode.due(data,now).isEmpty())
        assertEquals(1,FocusMode.due(data,now.plusDays(1)).size)
        PrivateStore.putTasks(data,listOf(late))
        assertTrue(FocusMode.due(data,now.plusDays(1)).isEmpty())
        assertEquals("SKIPPED",response.getString("status"))
    }
    @Test fun previewWordingIsVariedForEveryTone() {
        val all=ReminderTone.values().flatMap { tone ->
            FocusNudgeCopy.phrases(tone).also { phrases ->
                assertEquals(12,phrases.size)
                assertTrue(phrases.all { it.isNotBlank() })
                assertEquals(12,phrases.toSet().size)
            }
        }
        assertEquals(36,all.toSet().size)
    }
    @Test fun screenSupportsOptInAndImmediateExit() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val context=instrumentation.targetContext
        val store=PrivateStore(context)
        val original=store.read()
        fun find(view:View,label:String):TextView? {
            if(view is TextView && view.text.toString()==label)return view
            if(view is ViewGroup) for(i in 0 until view.childCount) find(view.getChildAt(i),label)?.let{return it}
            return null
        }
        fun choice(view:View):CheckBox? {
            if(view is CheckBox && view.text.toString().startsWith(early.title))return view
            if(view is ViewGroup) for(i in 0 until view.childCount) choice(view.getChildAt(i))?.let{return it}
            return null
        }
        try {
            store.write(fixture())
            val activity=instrumentation.startActivitySync(Intent(context,MainActivity::class.java)
                .putExtra("anchor_tab","Focus").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                instrumentation.waitForIdleSync()
                instrumentation.runOnMainSync {
                    fun click(label:String) { (find(activity.window.decorView,label) as Button).performClick() }
                    assertNotNull(find(activity.window.decorView,"Preview a reminder"))
                    assertFalse(FocusMode.enabled(store.read()))
                    choice(activity.window.decorView)!!.performClick()
                    assertTrue(FocusMode.selected(store.read(),early.id))
                    click("Turn on focus")
                    assertTrue(FocusMode.enabled(store.read()))
                    click("Pause for 30 minutes")
                    assertTrue(FocusMode.paused(store.read(),ZonedDateTime.now()))
                    click("Resume focus")
                    click("Turn off focus")
                    assertFalse(FocusMode.enabled(store.read()))
                    click("Back to today")
                    assertNotNull(find(activity.window.decorView,"My routine"))
                    assertFalse(store.read().has("responses"))
                }
            } finally { instrumentation.runOnMainSync { activity.finish() } }
        } finally { store.write(original) }
    }
}
