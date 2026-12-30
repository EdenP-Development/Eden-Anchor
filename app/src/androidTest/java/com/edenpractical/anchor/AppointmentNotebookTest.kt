package com.edenpractical.anchor
import android.content.Intent
import android.os.ParcelFileDescriptor
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import android.provider.CalendarContract
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.*

@RunWith(AndroidJUnit4::class)
class AppointmentNotebookTest {
    @Test fun localNotebookSupportsExplicitDatesAndStatuses() {
        val data=JSONObject().put("plan",JSONObject().put("warning","Synthetic"))
        val whenLocal=LocalDateTime.of(2030,5,1,9,0)
        val item=NotebookAppointment("test","Synthetic visit",AppointmentKind.CARE,whenLocal,"Synthetic location","Synthetic note")
        val later=item.copy(id="refill",kind=AppointmentKind.REFILL,whenLocal=whenLocal.plusDays(1))
        AppointmentNotebook.write(data,later)
        AppointmentNotebook.write(data,item)
        assertEquals(listOf(item,later),AppointmentNotebook.read(data))
        assertEquals(item,AppointmentNotebook.next(data,whenLocal))
        AppointmentNotebook.write(data,item.copy(status=AppointmentStatus.DONE))
        assertEquals(later,AppointmentNotebook.next(data,whenLocal))
        assertEquals("Synthetic",data.getJSONObject("plan").getString("warning"))
        assertThrows(IllegalArgumentException::class.java) { AppointmentNotebook.write(data,later.copy(title="")) }
        AppointmentNotebook.remove(data,later.id)
        assertNull(AppointmentNotebook.next(data,whenLocal))
    }
    @Test fun calendarDraftExcludesPrivateContentAndRejectsDstAmbiguity() {
        val item=NotebookAppointment("test","Synthetic private title",AppointmentKind.CARE,
            LocalDateTime.of(2030,5,1,9,0),"Private place","Private note")
        val zone=ZoneId.of("America/Chicago")
        val intent=AppointmentCalendar.intent(item,zone)!!
        assertEquals(Intent.ACTION_INSERT,intent.action)
        assertEquals("Appointment",intent.getStringExtra(CalendarContract.Events.TITLE))
        assertEquals(item.whenLocal.atZone(zone).toInstant().toEpochMilli(),intent.getLongExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME,-1))
        assertEquals(setOf(CalendarContract.Events.TITLE,CalendarContract.EXTRA_EVENT_BEGIN_TIME),intent.extras!!.keySet())
        assertNull(AppointmentCalendar.intent(item.copy(status=AppointmentStatus.DONE),zone))
        assertNull(AppointmentCalendar.intent(item.copy(whenLocal=LocalDateTime.of(2027,3,14,2,30)),zone))
        assertNull(AppointmentCalendar.intent(item.copy(whenLocal=LocalDateTime.of(2027,11,7,1,30)),zone))
    }
    @Test fun nextAppointmentAndNotebookAreAccessibleWithoutCompletingTasks() {
        val i=InstrumentationRegistry.getInstrumentation()
        val ctx=i.targetContext
        val store=PrivateStore(ctx)
        val before=store.read()
        val fixture=JSONObject()
        val item=NotebookAppointment("synthetic","Synthetic appointment",AppointmentKind.CARE,
            LocalDate.now().plusDays(2).atTime(9,30),"Synthetic place","Synthetic preparation")
        AppointmentNotebook.write(fixture,item)
        try {
            store.write(fixture)
            val activity=i.startActivitySync(Intent(ctx,MainActivity::class.java)
                .putExtra("anchor_tab","Today").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            fun find(v:View,label:String,button:Boolean):TextView? {
                if(v is TextView&&(!button||v is Button)&&v.text.toString()==label)return v
                if(v is ViewGroup)for(n in 0 until v.childCount)find(v.getChildAt(n),label,button)?.let{return it}
                return null
            }
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    assertNotNull(find(activity.window.decorView,item.title,false))
                    find(activity.window.decorView,"Appointments & refills",true)!!.performClick()
                    assertNotNull(find(activity.window.decorView,"Open in my calendar",true))
                    assertNotNull(find(activity.window.decorView,"No Anchor reminder",false))
                    assertNotNull(find(activity.window.decorView,item.note,false))
                    assertEquals(fixture.toString(),store.read().toString())
                }
                i.waitForIdleSync()
                ParcelFileDescriptor.AutoCloseInputStream(i.uiAutomation.executeShellCommand(
                    "screencap -p /data/local/tmp/anchor-appointments.png")).use { it.readBytes() }
            } finally { i.runOnMainSync { activity.finish() } }
        } finally { store.write(before) }
    }
}
