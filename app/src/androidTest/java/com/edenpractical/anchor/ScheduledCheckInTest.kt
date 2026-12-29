package com.edenpractical.anchor

import android.content.Intent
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
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class ScheduledCheckInTest {
    private val task=DailyTask("demo-check","Example check-in",8,0,TaskKind.CHECK_IN,true)
    private val med=DailyTask("demo-med","Example medication",9,0,TaskKind.MEDICATION,true)
    private val now=Instant.parse("2026-12-28T14:00:00Z")
    private val day=LocalDate.of(2026,12,28)

    @Test fun linkedCheckInPreservesMedicationAndCorrectsWithoutDuplicates() {
        val data=JSONObject()
        PrivateStore.putTasks(data,listOf(task,med))
        CheckInRecords.save(data,3,"General",now)
        CheckInRecords.save(data,2,"Example",now,task,day)
        assertEquals("COMPLETE",data.getJSONObject("responses").getJSONObject(task.key(day)).getString("status"))
        assertFalse(data.getJSONObject("responses").has(med.key(day)))
        CheckInRecords.save(data,4,"Corrected",now.plusSeconds(60),task,day)
        assertEquals(2,data.getJSONArray("checkIns").length())
        assertEquals(4,CheckInRecords.forOccurrence(data,task.key(day))!!.getInt("mood"))
        assertEquals(1,data.getJSONArray("responseLog").length())
        assertEquals(TaskKind.CHECK_IN,PrivateStore.tasks(data).first().kind)
    }
    @Test fun rejectsMedicationAsMoodTask() {
        val data=JSONObject()
        PrivateStore.putTasks(data,listOf(task,med))
        try { CheckInRecords.save(data,3,"No",now,med,day);fail("Medication accepted") }
        catch (_:IllegalArgumentException) {}
        assertFalse(data.has("responses"))
        assertFalse(data.has("checkIns"))
    }
    @Test fun scheduledCheckInScreenDoesNotRecordUntilSaved() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val context=instrumentation.targetContext
        val store=PrivateStore(context)
        val original=store.read()
        val fixture=JSONObject()
        PrivateStore.putTasks(fixture,listOf(task,med))
        try {
            store.write(fixture)
            val activity=instrumentation.startActivitySync(Intent(context,MainActivity::class.java)
                .putExtra("anchor_tab","Today").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                instrumentation.waitForIdleSync()
                instrumentation.runOnMainSync {
                    fun find(view:View,label:String):Button? {
                        if(view is Button && view.text.toString()==label) return view
                        if(view is ViewGroup) for(i in 0 until view.childCount) find(view.getChildAt(i),label)?.let { return it }
                        return null
                    }
                    fun tap(label:String) {
                        val target=find(activity.window.decorView,label)
                        assertNotNull("Missing "+label,target);target!!.performClick()
                    }
                    tap("Record check-in")
                    tap("Okay")
                    assertFalse(store.read().has("responses"))
                    tap("Save check-in")
                    val saved=store.read()
                    val key=task.key(LocalDate.now())
                    assertEquals("COMPLETE",saved.getJSONObject("responses").getJSONObject(key).getString("status"))
                    assertFalse(saved.getJSONObject("responses").has(med.key(LocalDate.now())))
                    assertEquals(3,CheckInRecords.forOccurrence(saved,key)!!.getInt("mood"))
                    tap("Show recorded tasks (1)")
                    tap("Update check-in")
                    assertTrue(find(activity.window.decorView,"Okay")!!.isSelected)
                    tap("Good")
                    tap("Save check-in")
                    assertEquals(1,store.read().getJSONArray("checkIns").length())
                    assertEquals(4,CheckInRecords.forOccurrence(store.read(),key)!!.getInt("mood"))
                }
            } finally { instrumentation.runOnMainSync { activity.finish() } }
        } finally {
            Reminders.cancel(context,task);Reminders.cancel(context,med);store.write(original)
        }
    }
}
