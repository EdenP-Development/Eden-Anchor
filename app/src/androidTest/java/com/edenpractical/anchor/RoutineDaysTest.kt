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
import java.time.*

@RunWith(AndroidJUnit4::class)
class RoutineDaysTest {
    private val zone=ZoneId.of("America/Chicago")
    private val monday=LocalDate.of(2026,1,5)
    private val weekly=DailyTask("weekly","Sample routine",8,0,TaskKind.ROUTINE,true,setOf(DayOfWeek.MONDAY))
    @Test fun weeklyFollowupsAndNextOccurrenceSkipUnscheduledDays() {
        val t=weekly
        assertTrue(t.occursOn(monday))
        assertFalse(t.occursOn(monday.plusDays(1)))
        assertEquals(3,t.reminderSlots(monday,zone).size)
        assertTrue(t.reminderSlots(monday.plusDays(1),zone).isEmpty())
        val after=ZonedDateTime.of(monday,LocalTime.of(9,0),zone)
        assertEquals(monday.plusWeeks(1),t.next(after).toLocalDate())
        assertEquals(monday.plusWeeks(1),t.nextReminder(after){false}?.toLocalDate())
        assertEquals(monday.plusWeeks(2),t.nextReminder(after){it==monday.plusWeeks(1)}?.toLocalDate())
        val data=JSONObject()
        assertEquals(monday.plusWeeks(1),Accountability.next(data,t,after)?.toLocalDate())
        assertTrue(Accountability.slots(data,t,monday.plusDays(1),zone).isEmpty())
    }
    @Test fun legacyDailyAndPortableSelectedDaysRoundTripWithoutHistoryChanges() {
        val data=JSONObject().put("tasks",org.json.JSONArray().put(JSONObject()
            .put("id","legacy").put("title","Sample").put("hour",8).put("minute",0).put("kind","ROUTINE")))
        val original=PrivateStore.tasks(data).single()
        assertEquals(DailyTask.ALL_DAYS,original.days)
        PrivateStore.putTasks(data,listOf(original,weekly))
        assertFalse(data.getJSONArray("tasks").getJSONObject(0).has("days"))
        assertEquals(listOf(original,weekly),PrivateStore.tasks(PortableSnapshot.decode(PortableSnapshot.encode(data))))
        assertThrows(Exception::class.java){weekly.copy(days=emptySet())}
        assertThrows(Exception::class.java){weekly.copy(kind=TaskKind.MEDICATION)}
        val invalid=JSONObject(data.toString())
        invalid.getJSONArray("tasks").getJSONObject(1).put("days",org.json.JSONArray().put("MONDAY").put("MONDAY"))
        assertThrows(Exception::class.java){PortableSnapshot.encode(invalid)}
    }
    @Test fun offDayHasNoFocusOrAttachmentAuthority() {
        val data=JSONObject()
        PrivateStore.putTasks(data,listOf(weekly))
        FocusMode.setEnabled(data,true);FocusMode.select(data,weekly.id,true)
        val mondayNow=ZonedDateTime.of(monday,LocalTime.of(9,0),zone)
        assertEquals(listOf(weekly),FocusMode.due(data,mondayNow))
        assertTrue(FocusMode.due(data,mondayNow.plusDays(1)).isEmpty())
        val tag="a".repeat(64)
        NfcBindings.bind(data,weekly.id,tag)
        assertTrue(NfcBindings.canAssist(data,weekly,monday,monday,tag))
        assertFalse(NfcBindings.canAssist(data,weekly,monday.plusDays(1),monday.plusDays(1),tag))
        assertFalse(PhotoRecords.canAttach(data,weekly,monday.plusDays(1),monday.plusDays(1)))
        data.put(AnchorWidget.PROGRESS_KEY,true)
        assertTrue(AnchorWidget.summary(data,monday.plusDays(1)).contains("No scheduled tasks"))
    }
    @Test fun dayWithoutTasksStillHasScheduleManagement() {
        val i=InstrumentationRegistry.getInstrumentation()
        val ctx=i.targetContext
        val store=PrivateStore(ctx)
        val prior=store.read()
        val fixture=JSONObject()
        PrivateStore.putTasks(fixture,listOf(weekly.copy(days=setOf(LocalDate.now().dayOfWeek.plus(1)))))
        try {
            store.write(fixture)
            val activity=i.startActivitySync(Intent(ctx,MainActivity::class.java).putExtra("anchor_tab","Today").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            fun labels(v:View):List<String> {
                val found=mutableListOf<String>()
                if(v is TextView)found.add(v.text.toString())
                if(v is ViewGroup)for(n in 0 until v.childCount)found.addAll(labels(v.getChildAt(n)))
                return found
            }
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    val today=labels(activity.window.decorView)
                    assertTrue(today.contains("Nothing scheduled today"))
                    assertTrue(today.contains("Manage schedule"))
                    assertTrue(today.contains("+ Add task"))
                    assertFalse(today.contains(weekly.title))
                    assertFalse(today.contains("+ Add your first task"))
                }
            }finally{i.runOnMainSync{activity.finish()}}
        }finally{store.write(prior)}
    }
}
